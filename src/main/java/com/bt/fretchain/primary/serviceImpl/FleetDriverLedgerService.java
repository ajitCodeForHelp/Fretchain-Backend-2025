package com.bt.fretchain.primary.serviceImpl;

import com.bt.fretchain.exception.BadRequestException;
import com.bt.fretchain.exception.ResourceNotFoundException;
import com.bt.fretchain.primary.pojo.Driver;
import com.bt.fretchain.primary.pojo.FleetDriverEntry;
import com.bt.fretchain.primary.pojo.FleetDriverEntry.Status;
import com.bt.fretchain.primary.pojo.FleetDriverEntry.Type;
import com.bt.fretchain.primary.pojo.FleetDriverTerms;
import com.bt.fretchain.primary.pojo.FleetDriverTerms.Model;
import com.bt.fretchain.primary.pojo.SystemUser;
import com.bt.fretchain.primary.repository.DriverRepository;
import com.bt.fretchain.primary.repository.FleetDriverEntryRepository;
import com.bt.fretchain.primary.repository.FleetDriverTermsRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.*;

/**
 * The private record between a fleet owner and his drivers: what was agreed, what each driver earned from his trips, what the
 * owner paid, and the cash the driver still holds. Tracking only: Fretchain pays the owner and nothing here moves money.
 * Balance owed to the driver = earned - paid - cash held (cash collected minus cash handed over).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FleetDriverLedgerService {

    private final FleetDriverTermsRepository termsRepo;
    private final FleetDriverEntryRepository entries;
    private final DriverRepository drivers;

    // ------------------------------------------------------------------ called when a trip is delivered and settled

    /** Never throws: the settlement of the order must not depend on this record. */
    @Transactional
    public void onTripSettled(Driver driver, String orderType, String orderUuid, String orderNumber, BigDecimal ownerEarning, BigDecimal cashCollected) {
        try {
            if (driver == null || driver.getVendor() == null) return;
            Long vendorId = driver.getVendor().getRecordId();
            FleetDriverTerms t = termsRepo.findByDriverIdAndDeletedFalse(driver.getRecordId()).orElse(null);
            LocalDate start = t == null ? null : t.getStartDate();
            if (start != null && LocalDate.now().isBefore(start)) return;

            if (t != null && t.getValue() != null && ownerEarning != null) {
                BigDecimal earned = null;
                if (t.getModel() == Model.PERCENT) earned = ownerEarning.multiply(t.getValue()).divide(BigDecimal.valueOf(100), 0, RoundingMode.HALF_UP);
                else if (t.getModel() == Model.PER_TRIP) earned = t.getValue().setScale(0, RoundingMode.HALF_UP);
                if (earned != null && earned.signum() > 0) {
                    add(driver.getRecordId(), vendorId, Type.EARNING, earned, LocalDate.now(), null,
                            "Trip " + orderNumber, orderType, orderUuid, orderNumber, true, null, "trip-earning:" + orderType + ":" + orderUuid);
                }
            }
            if (cashCollected != null && cashCollected.signum() > 0 && (start == null || !LocalDate.now().isBefore(start))) {
                add(driver.getRecordId(), vendorId, Type.CASH_COLLECTED, cashCollected.setScale(0, RoundingMode.HALF_UP), LocalDate.now(), null,
                        "Cash collected on " + orderNumber, orderType, orderUuid, orderNumber, true, null, "trip-cash:" + orderType + ":" + orderUuid);
            }
        } catch (Exception e) {
            log.warn("Fleet driver record for {} {} was not written: {}", orderType, orderNumber, e.toString());
        }
    }

    // ------------------------------------------------------------------ owner side

    @Transactional(readOnly = true)
    public List<Map<String, Object>> summary(SystemUser vendor) {
        List<Driver> list = drivers.findByVendor_UuidAndActiveTrueAndDeletedFalseOrderByFullNameAsc(vendor.getUuid());
        List<Map<String, Object>> out = new ArrayList<>();
        for (Driver d : list) out.add(row(d, vendor.getRecordId()));
        return out;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> detail(SystemUser vendor, String driverUuid) {
        Driver d = ownDriver(vendor, driverUuid);
        Map<String, Object> m = row(d, vendor.getRecordId());
        m.put("entries", entries.findTop200ByDriverIdAndVendorIdAndDeletedFalseOrderByEntryDateDescRecordIdDesc(d.getRecordId(), vendor.getRecordId()).stream().map(this::view).toList());
        return m;
    }

    @Transactional
    public Map<String, Object> setTerms(SystemUser vendor, String driverUuid, String model, BigDecimal value, LocalDate startDate) {
        Driver d = ownDriver(vendor, driverUuid);
        Model m;
        try { m = Model.valueOf(String.valueOf(model)); } catch (Exception e) { throw new BadRequestException("fleetpay.model.invalid"); }
        if (m == Model.PERCENT && (value == null || value.signum() < 0 || value.compareTo(BigDecimal.valueOf(100)) > 0)) throw new BadRequestException("fleetpay.percent.invalid");
        if ((m == Model.PER_TRIP || m == Model.SALARY) && (value == null || value.signum() < 0)) throw new BadRequestException("fleetpay.amount.invalid");
        FleetDriverTerms t = termsRepo.findByDriverIdAndDeletedFalse(d.getRecordId()).orElseGet(FleetDriverTerms::new);
        t.setDriverId(d.getRecordId());
        t.setVendorId(vendor.getRecordId());
        t.setModel(m);
        t.setValue(m == Model.MANUAL ? null : value);
        t.setStartDate(startDate == null ? LocalDate.now() : startDate);
        termsRepo.save(t);
        return row(d, vendor.getRecordId());
    }

    @Transactional
    public Map<String, Object> record(SystemUser vendor, String driverUuid, String kind, BigDecimal amount, String method, String note, LocalDate date) {
        Driver d = ownDriver(vendor, driverUuid);
        if (amount == null || amount.signum() <= 0) throw new BadRequestException("fleetpay.amount.invalid");
        amount = amount.setScale(0, RoundingMode.HALF_UP);
        Type type = switch (String.valueOf(kind)) {
            case "PAYOUT" -> Type.PAYOUT;
            case "CASH_HANDOVER" -> Type.CASH_HANDOVER;
            case "EARNING" -> Type.EARNING;
            default -> throw new BadRequestException("fleetpay.kind.invalid");
        };
        LocalDate day = date == null || date.isAfter(LocalDate.now()) ? LocalDate.now() : date;
        FleetDriverEntry e = add(d.getRecordId(), vendor.getRecordId(), type, amount, day, trim(method, 30), trim(note, 500), null, null, null, false,
                type == Type.PAYOUT ? Status.RECORDED : null, null);
        return view(e);
    }

    /** The owner may remove what he typed, unless the driver has already confirmed it. Trip entries made by the system stay. */
    @Transactional
    public void remove(SystemUser vendor, String entryUuid) {
        FleetDriverEntry e = entries.findByUuidAndDeletedFalse(entryUuid).orElseThrow(() -> new ResourceNotFoundException("record.notfound"));
        if (!Objects.equals(e.getVendorId(), vendor.getRecordId())) throw new ResourceNotFoundException("record.notfound");
        if (e.isAuto()) throw new BadRequestException("fleetpay.entry.auto");
        if (e.getStatus() == Status.CONFIRMED) throw new BadRequestException("fleetpay.entry.confirmed");
        e.setDeleted(true);
        entries.save(e);
    }

    // ------------------------------------------------------------------ driver side

    @Transactional(readOnly = true)
    public Map<String, Object> mine(Driver driver) {
        Map<String, Object> m = new LinkedHashMap<>();
        if (driver.getVendor() == null) { m.put("fleet", false); return m; }
        Long vendorId = driver.getVendor().getRecordId();
        m.put("fleet", true);
        m.put("ownerName", driver.getVendor().getFullName());
        m.putAll(row(driver, vendorId));
        m.put("entries", entries.findTop200ByDriverIdAndVendorIdAndDeletedFalseOrderByEntryDateDescRecordIdDesc(driver.getRecordId(), vendorId).stream().map(this::view).toList());
        return m;
    }

    @Transactional
    public Map<String, Object> respond(Driver driver, String entryUuid, boolean confirm, String note) {
        FleetDriverEntry e = entries.findByUuidAndDeletedFalse(entryUuid).orElseThrow(() -> new ResourceNotFoundException("record.notfound"));
        if (!Objects.equals(e.getDriverId(), driver.getRecordId()) || e.getType() != Type.PAYOUT) throw new ResourceNotFoundException("record.notfound");
        if (confirm) {
            e.setStatus(Status.CONFIRMED);
            e.setConfirmedAt(java.time.LocalDateTime.now());
            e.setDisputeNote(null);
        } else {
            if (e.getStatus() == Status.CONFIRMED) throw new BadRequestException("fleetpay.entry.confirmed");
            e.setStatus(Status.DISPUTED);
            e.setDisputeNote(trim(note, 500));
        }
        entries.save(e);
        return view(e);
    }

    // ------------------------------------------------------------------ helpers

    private Map<String, Object> row(Driver d, Long vendorId) {
        BigDecimal earned = BigDecimal.ZERO, paid = BigDecimal.ZERO, collected = BigDecimal.ZERO, handed = BigDecimal.ZERO;
        for (Object[] r : entries.totals(d.getRecordId(), vendorId)) {
            BigDecimal v = (BigDecimal) r[1];
            switch ((Type) r[0]) {
                case EARNING -> earned = v;
                case PAYOUT -> paid = v;
                case CASH_COLLECTED -> collected = v;
                case CASH_HANDOVER -> handed = v;
            }
        }
        BigDecimal cashHeld = collected.subtract(handed);
        FleetDriverTerms t = termsRepo.findByDriverIdAndDeletedFalse(d.getRecordId()).orElse(null);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("driverUuid", d.getUuid());
        m.put("driverName", d.getFullName());
        m.put("mobile", d.getMobile());
        m.put("model", t == null ? Model.MANUAL.name() : t.getModel().name());
        m.put("value", t == null ? null : t.getValue());
        m.put("startDate", t == null ? null : t.getStartDate());
        m.put("earned", earned);
        m.put("paid", paid);
        m.put("cashHeld", cashHeld);
        m.put("balance", earned.subtract(paid).subtract(cashHeld));   // positive: the owner owes the driver; negative: the driver owes the owner
        return m;
    }

    private Map<String, Object> view(FleetDriverEntry e) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("uuid", e.getUuid());
        m.put("type", e.getType().name());
        m.put("amount", e.getAmount());
        m.put("date", e.getEntryDate());
        m.put("method", e.getMethod());
        m.put("note", e.getNote());
        m.put("orderNumber", e.getOrderNumber());
        m.put("auto", e.isAuto());
        m.put("status", e.getStatus() == null ? null : e.getStatus().name());
        m.put("confirmedAt", e.getConfirmedAt());
        m.put("disputeNote", e.getDisputeNote());
        return m;
    }

    private FleetDriverEntry add(Long driverId, Long vendorId, Type type, BigDecimal amount, LocalDate date, String method, String note,
                                 String orderType, String orderUuid, String orderNumber, boolean auto, Status status, String idemKey) {
        if (idemKey != null && entries.existsByIdemKey(idemKey)) return null;   // this trip was already recorded
        FleetDriverEntry e = new FleetDriverEntry();
        e.setDriverId(driverId); e.setVendorId(vendorId); e.setType(type); e.setAmount(amount); e.setEntryDate(date);
        e.setMethod(method); e.setNote(note); e.setOrderType(orderType); e.setOrderUuid(orderUuid); e.setOrderNumber(orderNumber);
        e.setAuto(auto); e.setStatus(status); e.setIdemKey(idemKey);
        return entries.save(e);
    }

    private Driver ownDriver(SystemUser vendor, String driverUuid) {
        Driver d = drivers.findByUuidAndDeletedFalse(driverUuid).orElseThrow(() -> new ResourceNotFoundException("record.notfound"));
        if (d.getVendor() == null || !Objects.equals(d.getVendor().getRecordId(), vendor.getRecordId())) throw new ResourceNotFoundException("record.notfound");
        return d;
    }

    private static String trim(String s, int max) {
        if (s == null) return null;
        String t = s.trim();
        return t.isEmpty() ? null : t.length() > max ? t.substring(0, max) : t;
    }
}
