package com.bt.fretchain.primary.serviceImpl;

import com.bt.fretchain.exception.BadRequestException;
import com.bt.fretchain.exception.ResourceNotFoundException;
import com.bt.fretchain.primary.dto.CustomerFreightOrderDTO;
import com.bt.fretchain.primary.pojo.*;
import com.bt.fretchain.primary.pojo.enums.*;
import com.bt.fretchain.primary.repository.*;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Mineral / bulk orders can need several loads (trucks x trips). Such an order is a PARENT with one child order per trip.
 * A trip is an ordinary freight order of its own: its driver, status, proofs, share of the price, share of the wallet payment and
 * settlement (commission, VAT, earning) all work as for any single order. The parent only follows its trips:
 *   - it is DELIVERED when the last trip is delivered (or cancelled), never when the first one is;
 *   - its total follows the trips that still count.
 * Drivers take trips one after another: staff can give a driver several trips (the next is offered when he finishes the previous),
 * and in AUTO mode trips are offered to the nearest drivers, as many at the same time as trucks were asked for.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FreightTripService {

    /** Raised by other services when a freight order changed (accepted, ...): its parent order must follow. */
    public record FreightOrderChanged(Long orderId) {
    }

    private static final int MAX_TRIPS = 200;

    private final FreightOrderRepository orders;
    private final FreightOrderAddressRepository addressRepo;
    private final FreightOrderChargeRepository chargeRepo;
    private final FreightOrderPricingRepository pricingRepo;
    private final FreightOrderBulkMaterialDetailRepository bulkRepo;
    private final FreightOrderStatusLogRepository logs;
    private final VehicleCategoryRepository vehicleCategories;
    private final DriverRepository drivers;
    private final FreightFinanceService finance;
    private final OfferService offers;
    private final DispatchService dispatch;
    private final OrderNotifier notifier;

    private final ObjectMapper json = new ObjectMapper().configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    // ------------------------------------------------------------------ split at placement

    /** One planned trip: which vehicle category carries it, and which truck line of the price it belongs to. */
    private record Plan(VehicleCategory category, int truckIndex) {
    }

    private List<Plan> plan(FreightOrder o) {
        List<Plan> out = new ArrayList<>();
        CustomerFreightOrderDTO.PricingOptions opts = null;
        try {
            if (o.getPricingOptions() != null && !o.getPricingOptions().isBlank()) opts = json.readValue(o.getPricingOptions(), CustomerFreightOrderDTO.PricingOptions.class);
        } catch (Exception e) { /* no options */ }
        if (opts != null && opts.getTrucks() != null && !opts.getTrucks().isEmpty()) {
            int i = 0;
            for (CustomerFreightOrderDTO.TruckLine t : opts.getTrucks()) {
                VehicleCategory vc = t.getVehicleCategoryUuid() == null || t.getVehicleCategoryUuid().isBlank() ? o.getVehicleCategory()
                        : vehicleCategories.findByUuidAndDeletedFalse(t.getVehicleCategoryUuid()).orElse(o.getVehicleCategory());
                int trips = Math.max(1, t.getTrips() == null ? 1 : t.getTrips());
                for (int k = 0; k < trips; k++) out.add(new Plan(vc, i));
                i++;
            }
            return out;
        }
        FreightOrderBulkMaterialDetail d = bulkRepo.findByFreightOrder(o).orElse(null);
        int trucks = Math.max(1, d == null || d.getNumberOfTrucksNeeded() == null ? 1 : d.getNumberOfTrucksNeeded());
        int trips = Math.max(1, d == null || d.getEstimatedNumberOfTrips() == null ? 1 : d.getEstimatedNumberOfTrips());
        for (int i = 0; i < trucks; i++) for (int k = 0; k < trips; k++) out.add(new Plan(o.getVehicleCategory(), i));
        return out;
    }

    /** Whole francs, split so that the pieces add up exactly to the total (the last piece takes the rounding). */
    private static List<BigDecimal> split(BigDecimal total, int n) {
        List<BigDecimal> out = new ArrayList<>();
        BigDecimal t = total == null ? BigDecimal.ZERO : total;
        BigDecimal each = t.divide(BigDecimal.valueOf(n), 0, RoundingMode.HALF_UP);
        BigDecimal used = BigDecimal.ZERO;
        for (int i = 0; i < n - 1; i++) { out.add(each); used = used.add(each); }
        out.add(t.subtract(used));
        return out;
    }

    /** The amounts of one line, divided over the children by weight; the pieces add up exactly. */
    private static List<BigDecimal> weighted(BigDecimal total, List<BigDecimal> weights) {
        BigDecimal t = total == null ? BigDecimal.ZERO : total;
        BigDecimal sum = weights.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        List<BigDecimal> out = new ArrayList<>();
        BigDecimal used = BigDecimal.ZERO;
        for (int i = 0; i < weights.size(); i++) {
            BigDecimal piece = i == weights.size() - 1 ? t.subtract(used)
                    : sum.signum() == 0 ? BigDecimal.ZERO : t.multiply(weights.get(i)).divide(sum, 0, RoundingMode.HALF_UP);
            out.add(piece);
            used = used.add(piece);
        }
        return out;
    }

    /**
     * Called right after a bulk order was placed and paid. When it needs more than one trip the trips are created and the parent
     * becomes their container. Returns true when it did so (the caller must then not dispatch the parent itself).
     */
    @Transactional
    public boolean splitIfNeeded(FreightOrder parent) {
        if (parent.getOrderType() != FreightOrderType.BULK_MATERIAL || parent.isTrip() || parent.getTripsTotal() != null) return false;
        List<Plan> trips = plan(parent);
        int n = trips.size();
        if (n <= 1) return false;
        if (n > MAX_TRIPS) throw new BadRequestException("freight.trips.toomany");

        List<FreightOrderCharge> lines = chargeRepo.findByFreightOrder_RecordIdOrderBySortOrderAscRecordIdAsc(parent.getRecordId());
        FreightOrderPricing pp = pricingRepo.findByFreightOrder(parent).orElse(null);
        FreightOrderBulkMaterialDetail bulk = bulkRepo.findByFreightOrder(parent).orElse(null);
        List<FreightOrderAddress> addrs = addressRepo.findByFreightOrderOrderBySequenceNoAsc(parent);

        // -- the price of each trip: transport lines follow their own truck, everything else is shared equally
        List<List<BigDecimal>> lineShares = new ArrayList<>();       // [line][trip]
        List<FreightOrderCharge> transport = lines.stream().filter(l -> "TRUCK_TRIPS".equals(l.getCode())).toList();
        int trucks = trips.stream().mapToInt(Plan::truckIndex).max().orElse(0) + 1;
        boolean aligned = transport.size() == trucks;
        int ti = 0;
        // helpers, workers, loading help and extra handling: on the first N trips only when the customer chose N, else on every trip
        int labourTrips = n;
        try {
            if (parent.getPricingOptions() != null && !parent.getPricingOptions().isBlank()) {
                int chosen = new com.fasterxml.jackson.databind.ObjectMapper().readTree(parent.getPricingOptions()).path("laborTrips").asInt(0);
                if (chosen >= 1) labourTrips = Math.min(n, chosen);
            }
        } catch (Exception ignored) {
            // an unreadable saved choice means "every trip"
        }
        java.util.Set<String> labourCodes = java.util.Set.of("HELPERS", "LABOUR", "LOADING_UNLOADING", "EXTENDED_HANDLING");
        for (FreightOrderCharge l : lines) {
            if (labourTrips < n && labourCodes.contains(l.getCode())) {
                List<BigDecimal> piece = split(l.getAmount(), labourTrips);
                BigDecimal[] byTrip = new BigDecimal[n];
                Arrays.fill(byTrip, BigDecimal.ZERO);
                for (int k = 0; k < labourTrips; k++) byTrip[k] = piece.get(k);
                lineShares.add(Arrays.asList(byTrip));
            } else if (aligned && "TRUCK_TRIPS".equals(l.getCode())) {
                int truck = ti++;
                List<Integer> mine = new ArrayList<>();
                for (int i = 0; i < n; i++) if (trips.get(i).truckIndex() == truck) mine.add(i);
                List<BigDecimal> piece = split(l.getAmount(), mine.size());
                BigDecimal[] byTrip = new BigDecimal[n];
                Arrays.fill(byTrip, BigDecimal.ZERO);
                for (int k = 0; k < mine.size(); k++) byTrip[mine.get(k)] = piece.get(k);
                lineShares.add(Arrays.asList(byTrip));
            } else {
                lineShares.add(split(l.getAmount(), n));
            }
        }
        // VAT follows each trip's taxable part
        List<BigDecimal> taxable = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            BigDecimal b = BigDecimal.ZERO;
            for (int li = 0; li < lines.size(); li++) if (Boolean.TRUE.equals(lines.get(li).getTaxable())) b = b.add(lineShares.get(li).get(i));
            taxable.add(b);
        }
        BigDecimal vatTotal = pp == null || pp.getTaxAmount() == null ? BigDecimal.ZERO : pp.getTaxAmount();
        List<BigDecimal> vat = weighted(vatTotal, taxable);
        List<BigDecimal> totals = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            BigDecimal t = vat.get(i);
            for (int li = 0; li < lines.size(); li++) t = t.add(lineShares.get(li).get(i));
            totals.add(t);
        }
        // the trips must add up to what the customer was billed; the last trip absorbs any difference
        BigDecimal billed = parent.getTotalAmount() == null ? BigDecimal.ZERO : parent.getTotalAmount();
        BigDecimal diff = billed.subtract(totals.stream().reduce(BigDecimal.ZERO, BigDecimal::add));
        if (diff.signum() != 0) { vat.set(n - 1, vat.get(n - 1).add(diff)); totals.set(n - 1, totals.get(n - 1).add(diff)); }
        List<BigDecimal> wallet = weighted(parent.getWalletPaid(), totals);
        for (int i = 0; i < n; i++) if (wallet.get(i).compareTo(totals.get(i)) > 0) wallet.set(i, totals.get(i));

        // -- the trips
        for (int i = 0; i < n; i++) {
            Plan p = trips.get(i);
            FreightOrder c = new FreightOrder();
            c.setOrderNumber(parent.getOrderNumber() + "-T" + (i + 1));
            c.setOrderType(parent.getOrderType());
            c.setOrderStatus(OrderStatus.PLACED);
            c.setPickupType(parent.getPickupType());
            c.setPickupDateTime(parent.getPickupDateTime());
            c.setCustomer(parent.getCustomer());
            c.setVehicleCategory(p.category() == null ? parent.getVehicleCategory() : p.category());
            c.setCategory(parent.getCategory());
            c.setSubCategory(parent.getSubCategory());
            c.setDistanceKm(parent.getDistanceKm());
            c.setEstimatedTimeMinutes(parent.getEstimatedTimeMinutes());
            c.setInstructionForDriver(parent.getInstructionForDriver());
            c.setTotalAmount(totals.get(i));
            c.setWalletPaid(wallet.get(i));
            c.setPaymentMethod(wallet.get(i).compareTo(totals.get(i)) >= 0 && totals.get(i).signum() > 0 ? StorePaymentMethod.WALLET
                    : wallet.get(i).signum() > 0 ? StorePaymentMethod.WALLET_PLUS_CASH : StorePaymentMethod.CASH_ON_DELIVERY);
            c.setParentOrder(parent);
            c.setTripNo(i + 1);
            c = orders.save(c);

            FreightOrderAddress pickup = null;
            List<FreightOrderAddress> drops = new ArrayList<>();
            for (FreightOrderAddress a : addrs) {
                FreightOrderAddress x = new FreightOrderAddress();
                x.setFreightOrder(c); x.setAddressRole(a.getAddressRole()); x.setSequenceNo(a.getSequenceNo()); x.setAddressType(a.getAddressType());
                x.setAddressName(a.getAddressName()); x.setContactName(a.getContactName()); x.setContactNumber(a.getContactNumber());
                x.setFullAddress(a.getFullAddress()); x.setLandmark(a.getLandmark()); x.setLatitude(a.getLatitude()); x.setLongitude(a.getLongitude());
                x = addressRepo.save(x);
                if (a.getAddressRole() == AddressRole.PICKUP) pickup = x; else drops.add(x);
            }
            c.setPickupAddress(pickup);
            // The drops are the DROP rows of freight_order_addresses (that is where every reader looks). The old
            // freight_order_drop_addresses link table is not written: older databases still hold a constraint on it that
            // points at a table which no longer exists, which made placing a multi-trip order fail.
            orders.save(c);

            if (bulk != null) {
                FreightOrderBulkMaterialDetail d = new FreightOrderBulkMaterialDetail();
                d.setFreightOrder(c); d.setMaterialType(bulk.getMaterialType()); d.setOtherMaterialType(bulk.getOtherMaterialType());
                d.setQuantityUnit(bulk.getQuantityUnit());
                d.setQuantity(bulk.getQuantity() == null ? null : Math.round(bulk.getQuantity() / n * 10.0) / 10.0);
                d.setEstimatedWeightKg(bulk.getEstimatedWeightKg() == null ? null : Math.round(bulk.getEstimatedWeightKg() / n * 10.0) / 10.0);
                d.setLoadingSite(bulk.getLoadingSite()); d.setSiteAccessibility(bulk.getSiteAccessibility()); d.setDeliverySite(bulk.getDeliverySite());
                d.setDeliveryTimeWindow(bulk.getDeliveryTimeWindow()); d.setDeliveryInstructions(bulk.getDeliveryInstructions());
                d.setNumberOfTrucksNeeded(1); d.setEstimatedNumberOfTrips(1);
                d.setDeliverySiteAccessibility(bulk.getDeliverySiteAccessibility()); d.setLoadingMethod(bulk.getLoadingMethod()); d.setUnloadingMethod(bulk.getUnloadingMethod());
                bulkRepo.save(d);
            }

            int sort = 0;
            for (int li = 0; li < lines.size(); li++) {
                FreightOrderCharge src = lines.get(li);
                FreightOrderCharge x = new FreightOrderCharge();
                x.setFreightOrder(c);
                x.setCode(src.getCode());
                boolean truckLine = aligned && "TRUCK_TRIPS".equals(src.getCode());
                x.setLabel(truckLine ? "Trip " + (i + 1) + " of " + n + ": " + (c.getVehicleCategory() == null ? "haulage" : c.getVehicleCategory().getNameEn()) : src.getLabel());
                x.setAmount(lineShares.get(li).get(i));
                x.setQuantity(BigDecimal.ONE);
                x.setUnitPrice(x.getAmount());
                x.setTaxable(src.getTaxable());
                x.setActual(false);
                x.setSortOrder(sort++);
                chargeRepo.save(x);
            }
            FreightOrderPricing cp = new FreightOrderPricing();
            cp.setFreightOrder(c);
            cp.setTaxAmount(vat.get(i));
            cp.setTotalAmount(totals.get(i));
            cp.setSubTotal(totals.get(i).subtract(vat.get(i)));
            pricingRepo.save(cp);

            finance.snapshot(c);                                // the rules in force now are frozen for this trip
            FreightOrderStatusLog l = new FreightOrderStatusLog();
            l.setFreightOrder(c);
            l.setOrderStatus(OrderStatus.PLACED);
            l.setRemarks("Trip " + (i + 1) + " of " + n);
            l.setStatusTime(LocalDateTime.now());
            logs.save(l);
        }
        parent.setTripsTotal(n);
        parent.setParallelTrucks(trucks);
        orders.save(parent);
        log.info("Order {} split into {} trips ({} at a time)", parent.getOrderNumber(), n, trucks);
        dispatchPending(parent);
        return true;
    }

    // ------------------------------------------------------------------ following the trips

    @EventListener
    @Transactional
    public void onChanged(FreightOrderChanged e) {
        orders.findById(e.orderId()).filter(FreightOrder::isTrip).ifPresent(c -> {
            refreshParent(c.getParentOrder());
            dispatchPending(c.getParentOrder());      // a driver took a trip: the drivers still free can be asked for the next one
        });
    }

    private static boolean cancelled(OrderStatus s) {
        return s == OrderStatus.CANCELLED_BY_ADMIN || s == OrderStatus.CANCELLED_BY_CUSTOMER || s == OrderStatus.CANCELLED_BY_DRIVER;
    }

    private static boolean waiting(FreightOrder t) {
        return t.getDriver() == null && (t.getOrderStatus() == OrderStatus.PLACED || t.getOrderStatus() == OrderStatus.DRIVER_REQUESTED);
    }

    /** Works out the parent's status, total and payment from its trips. */
    @Transactional
    public void refreshParent(FreightOrder parent) {
        if (parent == null) return;
        List<FreightOrder> ts = orders.findByParentOrderAndDeletedFalseOrderByTripNoAsc(parent);
        if (ts.isEmpty()) return;
        int delivered = 0, ended = 0;
        boolean started = false;
        BigDecimal total = BigDecimal.ZERO, wallet = BigDecimal.ZERO;
        for (FreightOrder t : ts) {
            if (t.getOrderStatus() == OrderStatus.DELIVERED) { delivered++; ended++; }
            else if (cancelled(t.getOrderStatus())) { ended++; continue; }
            else if (!waiting(t)) started = true;
            total = total.add(t.getTotalAmount() == null ? BigDecimal.ZERO : t.getTotalAmount());
            wallet = wallet.add(t.getWalletPaid() == null ? BigDecimal.ZERO : t.getWalletPaid());
        }
        OrderStatus next;
        if (ended == ts.size()) next = delivered > 0 ? OrderStatus.DELIVERED
                : (cancelled(parent.getOrderStatus()) ? parent.getOrderStatus() : OrderStatus.CANCELLED_BY_ADMIN);
        else next = started || delivered > 0 ? OrderStatus.ACCEPTED : OrderStatus.PLACED;     // ACCEPTED here means "in progress"
        boolean changed = parent.getOrderStatus() != next;
        parent.setTotalAmount(total);
        parent.setWalletPaid(wallet);
        parent.setOrderStatus(next);
        orders.save(parent);
        if (changed && cancelled(next)) finance.releaseCoupon(parent);
        if (changed) {
            FreightOrderStatusLog l = new FreightOrderStatusLog();
            l.setFreightOrder(parent);
            l.setOrderStatus(next);
            l.setRemarks(next == OrderStatus.DELIVERED ? "All trips delivered (" + delivered + " of " + ts.size() + ")"
                    : next == OrderStatus.ACCEPTED ? "In progress: " + delivered + " of " + ts.size() + " trips delivered" : null);
            l.setStatusTime(LocalDateTime.now());
            logs.save(l);
            notifier.freight(parent, next);
        }
    }

    /** A trip was delivered or cancelled: update the parent, then keep the work going. */
    @Transactional
    public void onTripFinished(FreightOrder trip) {
        FreightOrder parent = trip.getParentOrder();
        if (parent == null) return;
        refreshParent(parent);
        if (trip.getOrderStatus() == OrderStatus.DELIVERED) {
            List<FreightOrder> ts = orders.findByParentOrderAndDeletedFalseOrderByTripNoAsc(parent);
            long done = ts.stream().filter(x -> x.getOrderStatus() == OrderStatus.DELIVERED).count();
            FreightOrderStatusLog l = new FreightOrderStatusLog();
            l.setFreightOrder(parent);
            l.setOrderStatus(parent.getOrderStatus());
            l.setRemarks("Trip " + trip.getTripNo() + " of " + ts.size() + " delivered (" + done + " of " + ts.size() + " done)");
            l.setStatusTime(LocalDateTime.now());
            logs.save(l);
            // the driver who just finished goes on with the next trip staff gave him
            Driver d = trip.getDriver();
            if (d != null) {
                for (FreightOrder t : ts) {
                    if (t.getQueuedDriver() != null && t.getQueuedDriver().getRecordId().equals(d.getRecordId()) && waiting(t)) {
                        t.setQueuedDriver(null);
                        orders.save(t);
                        try {
                            offers.offerManual(t, d, "Next trip of the same order", null);
                            return;
                        } catch (BadRequestException ex) {
                            log.info("Could not offer the next trip {} to {}: {}", t.getOrderNumber(), d.getFullName(), ex.getMessage());
                        }
                    }
                }
            }
        }
        dispatchPending(parent);
    }

    /** AUTO mode: offer the trips still waiting (OfferService keeps the number running at once to the number of trucks). */
    @Transactional
    public void dispatchPending(FreightOrder parent) {
        if (dispatch.settings().getFreightMode() != AssignmentMode.AUTO) return;
        LocalDateTime limit = LocalDateTime.now().plusMinutes(dispatch.settings().getFreightScheduleLeadMinutes());
        for (FreightOrder t : orders.findByParentOrderAndDeletedFalseOrderByTripNoAsc(parent)) {
            if (!waiting(t) || t.getQueuedDriver() != null) continue;
            if (t.getPickupType() == PickupType.SCHEDULED && t.getPickupDateTime() != null && t.getPickupDateTime().isAfter(limit)) continue;   // the scheduler offers it later
            try {
                offers.dispatchNext(t);
            } catch (Exception e) {
                log.warn("Could not offer trip {}: {}", t.getOrderNumber(), e.getMessage());
            }
        }
    }

    // ------------------------------------------------------------------ staff

    /**
     * Gives a driver the next `count` trips of the order that have nobody yet. The first is offered now (the driver must accept it);
     * the others are his queue: each is offered when he has delivered the one before.
     */
    @Transactional
    public Map<String, Object> assignTrips(String parentUuid, String driverUuid, int count, SystemUser admin) {
        FreightOrder parent = parentOf(parentUuid);
        if (count < 1 || count > MAX_TRIPS) throw new BadRequestException("freight.trips.count.invalid");
        Driver driver = drivers.findByUuidAndDeletedFalse(driverUuid).orElseThrow(() -> new ResourceNotFoundException("driver.not.found"));
        if (!Boolean.TRUE.equals(driver.getVerified())) throw new BadRequestException("driver.not.verified");
        if (driver.getVehicle() == null || driver.getVehicle().getVehicleCategory() == null) throw new BadRequestException("driver.vehicle.not.assigned");

        List<FreightOrder> free = new ArrayList<>();
        for (FreightOrder t : orders.findByParentOrderAndDeletedFalseOrderByTripNoAsc(parent)) {
            if (!waiting(t) || t.getQueuedDriver() != null || offers.hasOpenOffer(t)) continue;
            if (t.getVehicleCategory() == null || !t.getVehicleCategory().getRecordId().equals(driver.getVehicle().getVehicleCategory().getRecordId())) continue;
            free.add(t);
            if (free.size() == count) break;
        }
        if (free.isEmpty()) throw new BadRequestException("freight.trips.none.free");

        // the trip he starts now (if he is free and online), the rest are his queue
        FreightOrder first = free.get(0);
        boolean startNow = dispatch.freightBlockingReason(driver, first) == null;
        int queued = 0;
        for (int i = 0; i < free.size(); i++) {
            FreightOrder t = free.get(i);
            if (i == 0 && startNow) {
                offers.offerManual(t, driver, "Admin: " + admin.getFullName(), admin.getRecordId());
            } else {
                t.setQueuedDriver(driver);
                orders.save(t);
                queued++;
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("offeredNow", startNow ? 1 : 0);
        out.put("queued", queued);
        out.put("driverName", driver.getFullName());
        return out;
    }

    /** Takes a trip back from a driver's queue. */
    @Transactional
    public void unqueue(String tripUuid) {
        FreightOrder t = orders.findByUuidAndDeletedFalse(tripUuid).filter(FreightOrder::isTrip).orElseThrow(() -> new ResourceNotFoundException("order.notfound"));
        t.setQueuedDriver(null);
        orders.save(t);
    }

    /**
     * Ends the order early: trips nobody has accepted yet are cancelled and their share of the payment goes back to the wallet.
     * Trips a driver already accepted or started are finished and paid as usual.
     */
    @Transactional
    public Map<String, Object> closeEarly(String parentUuid, OrderStatus by, String reason, SystemUser user) {
        FreightOrder parent = parentOf(parentUuid);
        int cancelled = 0, kept = 0;
        for (FreightOrder t : orders.findByParentOrderAndDeletedFalseOrderByTripNoAsc(parent)) {
            if (waiting(t)) { cancelTrip(t, by, reason, user); cancelled++; }
            else if (t.getOrderStatus() != OrderStatus.DELIVERED && !cancelled(t.getOrderStatus())) kept++;
        }
        refreshParent(parent);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("cancelledTrips", cancelled);
        out.put("tripsStillRunning", kept);
        return out;
    }

    /** The customer cancels the whole order: allowed while no trip has a driver. */
    @Transactional
    public void cancelByCustomer(FreightOrder parent, String reason, SystemUser customer) {
        List<FreightOrder> ts = orders.findByParentOrderAndDeletedFalseOrderByTripNoAsc(parent);
        if (ts.stream().anyMatch(t -> !waiting(t) && !cancelled(t.getOrderStatus()))) throw new BadRequestException("freight.cancel.notallowed");
        parent.setOrderStatus(OrderStatus.CANCELLED_BY_CUSTOMER);      // so the roll-up keeps who ended it
        for (FreightOrder t : ts) if (waiting(t)) cancelTrip(t, OrderStatus.CANCELLED_BY_CUSTOMER, reason, customer);
        refreshParent(parent);
    }

    /** Cancels one trip that has no driver yet and refunds its share. */
    @Transactional
    public void cancelTrip(FreightOrder t, OrderStatus by, String reason, SystemUser user) {
        if (!waiting(t)) throw new BadRequestException("freight.cancel.notallowed");
        offers.cancelOpen(t, "Trip cancelled");
        t.setQueuedDriver(null);
        t.setOrderStatus(by);
        t.setModifiedBy(user == null ? null : user.getRecordId());
        orders.save(t);
        finance.refundWallet(t);
        FreightOrderStatusLog l = new FreightOrderStatusLog();
        l.setFreightOrder(t);
        l.setOrderStatus(by);
        l.setRemarks(reason == null || reason.isBlank() ? "Trip cancelled" : reason.trim());
        l.setUpdatedBy(user);
        l.setStatusTime(LocalDateTime.now());
        logs.save(l);
    }

    // ------------------------------------------------------------------ what the screens show

    @Transactional(readOnly = true)
    public List<Map<String, Object>> tripsView(FreightOrder parent) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (FreightOrder t : orders.findByParentOrderAndDeletedFalseOrderByTripNoAsc(parent)) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("uuid", t.getUuid());
            m.put("orderNumber", t.getOrderNumber());
            m.put("tripNo", t.getTripNo());
            m.put("status", t.getOrderStatus().name());
            m.put("statusLabel", CustomerFreightTrackService.label(t.getOrderStatus(), 0, 1));
            m.put("totalAmount", t.getTotalAmount());
            m.put("vehicleCategory", t.getVehicleCategory() == null ? null : t.getVehicleCategory().getNameEn());
            m.put("driverName", t.getDriver() == null ? null : t.getDriver().getFullName());
            m.put("driverMobile", t.getDriver() == null ? null : t.getDriver().getMobile());
            m.put("queuedDriverName", t.getQueuedDriver() == null ? null : t.getQueuedDriver().getFullName());
            m.put("waiting", waiting(t));
            out.add(m);
        }
        return out;
    }

    /** Progress for lists and the tracking screen: [delivered, cancelled, total]. */
    @Transactional(readOnly = true)
    public int[] progress(FreightOrder parent) {
        int d = 0, c = 0, n = 0;
        for (FreightOrder t : orders.findByParentOrderAndDeletedFalseOrderByTripNoAsc(parent)) {
            n++;
            if (t.getOrderStatus() == OrderStatus.DELIVERED) d++;
            else if (cancelled(t.getOrderStatus())) c++;
        }
        return new int[]{d, c, n};
    }

    private FreightOrder parentOf(String uuid) {
        FreightOrder p = orders.findByUuidAndDeletedFalse(uuid).orElseThrow(() -> new ResourceNotFoundException("order.notfound"));
        if (!p.isTripParent()) throw new BadRequestException("freight.order.not.multitrip");
        return p;
    }
}
