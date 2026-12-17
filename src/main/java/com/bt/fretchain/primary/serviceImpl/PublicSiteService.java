package com.bt.fretchain.primary.serviceImpl;

import com.bt.fretchain.exception.BadRequestException;
import com.bt.fretchain.primary.pojo.*;
import com.bt.fretchain.primary.pojo.enums.OrderStatus;
import com.bt.fretchain.primary.pojo.enums.StoreOrderStatus;
import com.bt.fretchain.primary.pojo.enums.AddressRole;
import com.bt.fretchain.primary.repository.FreightOrderAddressRepository;
import com.bt.fretchain.primary.repository.FreightOrderRepository;
import com.bt.fretchain.primary.repository.FreightOrderStatusLogRepository;
import com.bt.fretchain.primary.repository.StoreOrderRepository;
import com.bt.fretchain.primary.repository.VehicleCategoryRepository;
import com.bt.fretchain.primary.service.FileUploadService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/** What the public website shows: the fleet, "track your shipment", and uploads for the sign-up forms. */
@Service
@RequiredArgsConstructor
public class PublicSiteService {

    private final VehicleCategoryRepository vehicleCategories;
    private final FreightOrderRepository freightOrders;
    private final FreightOrderAddressRepository freightAddresses;
    private final FreightOrderStatusLogRepository freightLogs;
    private final StoreOrderRepository storeOrders;
    private final FileUploadService fileUpload;

    private static final long MAX_UPLOAD_BYTES = 5L * 1024 * 1024;
    private static final Set<String> UPLOAD_TYPES = Set.of("image/jpeg", "image/png", "image/webp", "application/pdf");

    private final Map<String, long[]> trackCallers = new ConcurrentHashMap<>();    // caller -> {minute, count}
    private final Map<String, long[]> uploadCallers = new ConcurrentHashMap<>();   // caller -> {hour, count}

    // =====================================================================
    // Fleet
    // =====================================================================

    @Transactional(readOnly = true)
    public List<Map<String, Object>> fleet() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (VehicleCategory c : vehicleCategories.findByActiveTrueAndDeletedFalseOrderBySortOrderAsc()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("uuid", c.getUuid());
            m.put("nameEn", c.getNameEn());
            m.put("nameFr", c.getNameFr());
            m.put("iconUrl", c.getIconUrl());
            m.put("vehicleTypeEn", c.getVehicleType() == null ? null : c.getVehicleType().getNameEn());
            m.put("vehicleTypeFr", c.getVehicleType() == null ? null : c.getVehicleType().getNameFr());
            m.put("categoryEn", c.getCategory() == null ? null : c.getCategory().getNameEn());
            m.put("maxWeightKg", c.getMaxWeightKg());
            m.put("lengthCm", c.getLengthCm());
            m.put("widthCm", c.getWidthCm());
            m.put("heightCm", c.getHeightCm());
            out.add(m);
        }
        return out;
    }

    // =====================================================================
    // Track
    // =====================================================================

    private static String digits(String s) {
        return s == null ? "" : s.replaceAll("\\D", "");
    }

    /** Same phone number, whatever the country code or spaces: the last 8 digits decide. */
    private static boolean sameMobile(String a, String b) {
        String x = digits(a), y = digits(b);
        if (x.length() < 8 || y.length() < 8) return false;
        return x.substring(x.length() - 8).equals(y.substring(y.length() - 8));
    }

    private static String place(String full) {
        if (full == null) return null;
        // the street and house are private: show the last two parts (area, city)
        String[] parts = full.split(",");
        if (parts.length <= 2) return full.trim();
        return (parts[parts.length - 2].trim() + ", " + parts[parts.length - 1].trim());
    }

    private static Map<String, Object> point(Double lat, Double lng) {
        if (lat == null || lng == null) return null;
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("lat", lat);
        m.put("lng", lng);
        return m;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> track(String caller, String number, String mobile) {
        allowTrack(caller);
        String no = number == null ? "" : number.trim();
        if (no.isEmpty() || digits(mobile).length() < 8) throw new BadRequestException("track.notfound");

        Optional<FreightOrder> f = freightOrders.findByOrderNumberIgnoreCaseAndDeletedFalse(no);
        if (f.isPresent() && f.get().getOrderStatus() != OrderStatus.DRAFT && f.get().getOrderStatus() != OrderStatus.SAVED) {
            Map<String, Object> r = trackFreight(f.get(), mobile);
            if (r != null) return r;
        }
        for (StoreOrder o : storeOrders.findByOrderNumberIgnoreCaseAndDeletedFalse(no)) {
            if (sameMobile(o.getContactMobile(), mobile) || (o.getCustomer() != null && sameMobile(o.getCustomer().getMobile(), mobile))) {
                return trackStore(o);
            }
        }
        // same answer for "no such order" and "wrong number": nobody can probe for other people's orders
        throw new BadRequestException("track.notfound");
    }

    private Map<String, Object> trackFreight(FreightOrder o, String mobile) {
        boolean ok = o.getCustomer() != null && sameMobile(o.getCustomer().getMobile(), mobile);
        List<FreightOrderAddress> addrs = freightAddresses.findByFreightOrderOrderBySequenceNoAsc(o);
        if (!ok) ok = addrs.stream().anyMatch(a -> sameMobile(a.getContactNumber(), mobile));
        if (!ok) return null;

        OrderStatus st = o.getOrderStatus();
        boolean cancelled = st == OrderStatus.CANCELLED_BY_CUSTOMER || st == OrderStatus.CANCELLED_BY_DRIVER || st == OrderStatus.CANCELLED_BY_ADMIN;
        int stage = switch (st) {
            case DRIVER_ASSIGNED, ACCEPTED, PICKUP_STARTED, PICKUP_ARRIVED, LOADING_STARTED, LOADING_COMPLETED -> 1;
            case IN_TRANSIT, DROP_ARRIVED, UNLOADING_STARTED, UNLOADING_COMPLETED -> 2;
            case DELIVERED -> 3;
            default -> 0;
        };
        FreightOrderAddress pickupAddr = addrs.stream().filter(a -> a.getAddressRole() == AddressRole.PICKUP).findFirst().orElse(o.getPickupAddress());
        List<FreightOrderAddress> drops = addrs.stream().filter(a -> a.getAddressRole() == AddressRole.DROP).toList();
        FreightOrderAddress drop = drops.isEmpty() ? null : drops.get(Math.min(Math.max(o.getCurrentDropIndex() == null ? 0 : o.getCurrentDropIndex(), 0), drops.size() - 1));

        List<Map<String, Object>> timeline = new ArrayList<>();
        for (FreightOrderStatusLog l : freightLogs.findByFreightOrderOrderByStatusTimeAsc(o)) {
            Map<String, Object> t = new LinkedHashMap<>();
            t.put("status", l.getOrderStatus() == null ? null : l.getOrderStatus().name());
            t.put("time", l.getStatusTime());
            timeline.add(t);
        }
        Map<String, Object> r = base("FREIGHT", o.getOrderNumber(), st.name(), stage, cancelled);
        r.put("from", place(pickupAddr == null ? null : pickupAddr.getFullAddress()));
        r.put("to", place(drop == null ? null : drop.getFullAddress()));
        r.put("etaMinutes", o.getEstimatedTimeMinutes());
        r.put("distanceKm", o.getDistanceKm());
        r.put("pickup", pickupAddr == null ? null : point(pickupAddr.getLatitude(), pickupAddr.getLongitude()));
        r.put("drop", drop == null ? null : point(drop.getLatitude(), drop.getLongitude()));
        r.put("trips", o.getTripsTotal());
        r.put("timeline", timeline);
        driver(r, o.getDriver(), stage);
        return r;
    }

    private Map<String, Object> trackStore(StoreOrder o) {
        StoreOrderStatus st = o.getStatus();
        boolean cancelled = st == StoreOrderStatus.CANCELLED || st == StoreOrderStatus.REJECTED;
        int stage = switch (st) {
            case ACCEPTED, PREPARING, READY -> 1;
            case OUT_FOR_DELIVERY -> 2;
            case DELIVERED -> 3;
            default -> 0;
        };
        Double pLat = null, pLng = null;
        if (o.getShop() != null && o.getShop().getLatitude() != null) { pLat = o.getShop().getLatitude().doubleValue(); pLng = o.getShop().getLongitude().doubleValue(); }
        if (o.getRestaurant() != null && o.getRestaurant().getLatitude() != null) { pLat = o.getRestaurant().getLatitude().doubleValue(); pLng = o.getRestaurant().getLongitude().doubleValue(); }
        List<Map<String, Object>> timeline = new ArrayList<>();
        if (o.getLogs() != null) {
            for (StoreOrderStatusLog l : o.getLogs()) {
                Map<String, Object> t = new LinkedHashMap<>();
                t.put("status", l.getStatus() == null ? null : l.getStatus().name());
                t.put("time", l.getCreatedAt());
                timeline.add(t);
            }
        }
        Map<String, Object> r = base(o.getStoreType() == com.bt.fretchain.primary.pojo.enums.StoreType.SHOP ? "SHOP" : "FOOD", o.getOrderNumber(), st.name(), stage, cancelled);
        r.put("from", o.getStoreName());
        r.put("to", place(o.getDeliveryAddress()));
        r.put("etaMinutes", o.getEstimatedMinutes());
        r.put("distanceKm", o.getDistanceKm());
        r.put("pickup", point(pLat, pLng));
        r.put("drop", point(o.getDeliveryLatitude(), o.getDeliveryLongitude()));
        r.put("timeline", timeline);
        driver(r, o.getDriver(), stage);
        return r;
    }

    private static Map<String, Object> base(String type, String number, String status, int stage, boolean cancelled) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("type", type);
        r.put("orderNumber", number);
        r.put("status", status);
        r.put("stage", stage);
        r.put("cancelled", cancelled);
        return r;
    }

    /** The driver's first name and where he is: only while the goods are on their way. */
    private static void driver(Map<String, Object> r, Driver d, int stage) {
        if (d == null) { r.put("driver", null); return; }
        Map<String, Object> m = new LinkedHashMap<>();
        String full = d.getFullName() == null ? "" : d.getFullName().trim();
        m.put("firstName", full.contains(" ") ? full.substring(0, full.indexOf(' ')) : full);
        boolean live = stage >= 1 && stage <= 2 && d.getCurrentLat() != null && d.getCurrentLng() != null
                && d.getLastLocationUpdatedAt() != null && d.getLastLocationUpdatedAt().isAfter(LocalDateTime.now().minusMinutes(30));
        if (live) {
            m.put("lat", d.getCurrentLat());
            m.put("lng", d.getCurrentLng());
            m.put("updatedAt", d.getLastLocationUpdatedAt());
        }
        r.put("driver", m);
    }

    private void allowTrack(String caller) {
        long minute = System.currentTimeMillis() / 60000;
        long[] c = trackCallers.compute(caller == null ? "?" : caller, (k, v) -> v == null || v[0] != minute ? new long[]{minute, 1} : new long[]{minute, v[1] + 1});
        if (c[1] > 12) throw new BadRequestException("track.limit");
        if (trackCallers.size() > 20000) trackCallers.clear();
    }

    // =====================================================================
    // Upload
    // =====================================================================

    public String upload(String caller, MultipartFile file) {
        long hour = System.currentTimeMillis() / 3600000;
        long[] c = uploadCallers.compute(caller == null ? "?" : caller, (k, v) -> v == null || v[0] != hour ? new long[]{hour, 1} : new long[]{hour, v[1] + 1});
        if (c[1] > 40) throw new BadRequestException("upload.limit");
        if (uploadCallers.size() > 20000) uploadCallers.clear();
        if (file == null || file.isEmpty()) throw new BadRequestException("upload.invalid");
        if (file.getSize() > MAX_UPLOAD_BYTES) throw new BadRequestException("upload.toolarge");
        String type = file.getContentType() == null ? "" : file.getContentType().toLowerCase();
        if (!UPLOAD_TYPES.contains(type)) throw new BadRequestException("upload.invalid");
        return fileUpload.uploadCloudinaryFile(file);
    }
}
