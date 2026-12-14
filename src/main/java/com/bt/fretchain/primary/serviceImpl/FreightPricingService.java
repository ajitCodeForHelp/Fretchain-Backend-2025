package com.bt.fretchain.primary.serviceImpl;

import com.bt.fretchain.exception.BadRequestException;
import com.bt.fretchain.exception.ResourceNotFoundException;
import com.bt.fretchain.primary.dto.CustomerFreightOrderDTO;
import com.bt.fretchain.primary.dto.CustomerFreightOrderDTO.ChargeLine;
import com.bt.fretchain.primary.dto.CustomerFreightOrderDTO.EstimateRequest;
import com.bt.fretchain.primary.dto.CustomerFreightOrderDTO.EstimateResponse;
import com.bt.fretchain.primary.dto.CustomerFreightOrderDTO.PricingOptions;
import com.bt.fretchain.primary.finance.FreightPriceCalculator;
import com.bt.fretchain.primary.finance.FreightPriceCalculator.Fare;
import com.bt.fretchain.primary.finance.FreightPriceCalculator.Result;
import com.bt.fretchain.primary.finance.FreightPriceCalculator.Truck;
import com.bt.fretchain.primary.pojo.*;
import com.bt.fretchain.primary.pojo.enums.FreightOrderType;
import com.bt.fretchain.primary.repository.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static com.bt.fretchain.primary.finance.FinanceCalculator.xaf;

/**
 * Prices a freight order from the vehicle category's fares, the admin's rates (Finance > Freight pricing), the insurance and VAT in
 * Settings > Pricing, and what the customer chose. Returns the itemized lines; nothing is hidden: waiting time is announced
 * (free minutes and rate) and charged later from the measured arrival / departure times.
 */
@Service
@RequiredArgsConstructor
public class FreightPricingService {

    private final FreightPricingSettingRepository settingRepository;
    private final SystemPricingRepository systemPricingRepository;
    private final VehicleCategoryRepository vehicleCategoryRepository;
    private final CategoryRepository categoryRepository;
    private final FreightOrderChargeRepository chargeRepository;

    /** The admin's rates (Finance > Freight pricing). A rate left empty is not charged. */
    @Transactional(readOnly = true)
    public FreightPricingSetting rules() {
        FreightPricingSetting r = com.bt.fretchain.configuration.RequestMemo.get("freightPricingSetting",
                () -> settingRepository.findTopByOrderByRecordIdAsc().orElseGet(FreightPricingSetting::new));
        FreightPricingSetting merged = new FreightPricingSetting();
        copy(r, merged);
        return merged;
    }

    @Transactional(readOnly = true)
    public EstimateResponse estimate(VehicleCategory vc, EstimateRequest req) {
        SystemPricing sp = com.bt.fretchain.configuration.RequestMemo.get("systemPricing",
                () -> systemPricingRepository.findTopByOrderByRecordIdAsc().orElse(new SystemPricing()));
        FreightPricingSetting rules = rules();
        Category cargo = req.getCategoryUuid() == null ? null : categoryRepository.findByUuidAndDeletedFalse(req.getCategoryUuid()).orElse(null);
        PricingOptions o = req.getOptions() == null ? new PricingOptions() : req.getOptions();
        boolean mineral = req.getOrderType() == FreightOrderType.BULK_MATERIAL;

        // ---- mineral / bulk: truck lines (each its own category and trips), or trucks x trips of the chosen category
        List<Truck> trucks = new ArrayList<>();
        if (mineral) {
            if (o.getTrucks() != null && !o.getTrucks().isEmpty()) {
                for (CustomerFreightOrderDTO.TruckLine t : o.getTrucks()) {
                    VehicleCategory tc = t.getVehicleCategoryUuid() == null || t.getVehicleCategoryUuid().isBlank() ? vc
                            : vehicleCategoryRepository.findByUuidAndDeletedFalse(t.getVehicleCategoryUuid())
                            .orElseThrow(() -> new ResourceNotFoundException("vehicle.category.notfound"));
                    int trips = t.getTrips() == null ? 1 : t.getTrips();
                    if (trips < 1 || trips > 1000) throw new BadRequestException("freight.trips.invalid");
                    trucks.add(new Truck(tc.getNameEn(), fare(tc), trips));
                }
            } else {
                int n = Math.max(1, req.getNumberOfTrucks() == null ? 1 : req.getNumberOfTrucks());
                int trips = Math.max(1, req.getTripsPerTruck() == null ? 1 : req.getTripsPerTruck());
                for (int i = 0; i < n; i++) trucks.add(new Truck(vc.getNameEn(), fare(vc), trips));
            }
        }

        // ---- the extras this kind of order can have (the app shows only these; anything else sent is ignored)
        BigDecimal cargoValue = req.getCargoValue() != null ? req.getCargoValue() : o.getCargoValue();
        boolean hasValue = cargoValue != null && cargoValue.signum() > 0;
        boolean empty = Boolean.TRUE.equals(req.getContainerEmpty());
        List<String> allowed = allowedExtras(req.getOrderType(), empty, hasValue);
        boolean compulsory = cargo != null && Boolean.TRUE.equals(cargo.getInsuranceRequired());
        boolean insuranceChosen = allowed.contains("INSURANCE") && (o.getInsurance() != null ? o.getInsurance() : Boolean.TRUE.equals(req.getInsurance()));
        int helpers = allowed.contains("HELPERS") && o.getHelpers() != null ? Math.max(0, o.getHelpers()) : 0;
        boolean loadingUnloading = allowed.contains("LOADING_UNLOADING") && Boolean.TRUE.equals(o.getLoadingUnloading());
        int workers = allowed.contains("WORKERS") ? (o.getWorkers() != null ? o.getWorkers() : Boolean.TRUE.equals(req.getManualLaborRequired()) ? 1 : 0) : 0;
        boolean emergency = allowed.contains("EMERGENCY") && Boolean.TRUE.equals(o.getEmergency());
        double fallbackHours = o.getEquipmentHours() == null ? 0 : Math.max(0, o.getEquipmentHours());
        double forkliftH = req.getForkliftHours() != null ? req.getForkliftHours() : fallbackHours;
        double craneH = req.getCraneHours() != null ? req.getCraneHours() : fallbackHours;
        double trolleyH = req.getTrolleyHours() != null ? req.getTrolleyHours() : fallbackHours;
        LocalDateTime when = req.getPickupDateTime() == null ? LocalDateTime.now() : req.getPickupDateTime();
        // mineral / bulk: people-based extras repeat on every trip, or on the first N trips the customer chose
        int totalTrips = trucks.stream().mapToInt(Truck::trips).sum();
        int labourTrips = !mineral || totalTrips <= 1 ? 1
                : Math.min(totalTrips, Math.max(1, o.getLaborTrips() == null ? totalTrips : o.getLaborTrips()));

        Result res = FreightPriceCalculator.price(new FreightPriceCalculator.Input(
                mineral, fare(vc), req.getDistanceKm(), req.getDropCount() == null ? 1 : req.getDropCount(), vc.getMultiDropCharges(), trucks,
                insuranceChosen, compulsory, cargoValue, sp.getInsurancePercentage(),
                helpers, loadingUnloading, Math.max(0, workers),
                o.getHandlingHours() == null ? 0 : Math.max(0, o.getHandlingHours()),
                Boolean.TRUE.equals(req.getForkliftNeeded()), Boolean.TRUE.equals(req.getCraneNeeded()), Boolean.TRUE.equals(req.getTrolleyNeeded()),
                Math.max(0, forkliftH), Math.max(0, craneH), Math.max(0, trolleyH),
                Boolean.TRUE.equals(req.getDangerousGoods()) && !empty, Boolean.TRUE.equals(req.getTemperatureSensitive()), emergency,
                isNight(when, rules), sp.getTaxPercentage(), rules, labourTrips));

        EstimateResponse out = new EstimateResponse();
        out.setAllowedExtras(allowed);
        int order = 0;
        for (FreightPriceCalculator.Line l : res.lines()) {
            ChargeLine c = new ChargeLine();
            c.setCode(l.code());
            c.setLabel(l.label());
            c.setQuantity(l.quantity());
            c.setUnitPrice(l.unitPrice());
            c.setAmount(l.amount());
            c.setTaxable(l.taxable());
            out.getLines().add(c);
            order++;
        }
        out.setVatPercent(sp.getTaxPercentage() == null ? BigDecimal.ZERO : sp.getTaxPercentage());
        out.setInsuranceRequired(cargo != null && Boolean.TRUE.equals(cargo.getInsuranceRequired()));
        out.setTaxAmount(res.vat());
        out.setSubTotal(res.subTotal());
        out.setTotalAmount(res.total());
        // fields the older screens read
        out.setBaseCharges(xaf(vc.getBaseCharges()));
        out.setBaseFare(xaf(vc.getBaseFare()));
        out.setAdminServiceCharge(BigDecimal.ZERO);
        out.setMultiDropCharges(sum(res, "MULTI_DROP"));
        out.setInsuranceCharges(sum(res, "INSURANCE"));
        out.setHelperCharges(sum(res, "HELPERS", "LOADING_UNLOADING", "LABOUR"));
        out.setHandlingCharges(sum(res, "EXTENDED_HANDLING", "FORKLIFT", "CRANE", "TROLLEY", "DANGEROUS_GOODS", "TEMPERATURE", "NIGHT", "EMERGENCY"));
        out.setExtraKmFare(sum(res, "TRANSPORT", "TRUCK_TRIPS").subtract(out.getBaseCharges()).subtract(out.getBaseFare()).max(BigDecimal.ZERO));

        out.setWaiting(waitingInfo(rules));
        return out;
    }

    /**
     * The extras each kind of order can have. An empty container carries no cargo (only help with loading / unloading and
     * emergency); mineral orders take no cargo value, so no insurance; insurance needs the cargo value from the order form.
     */
    public static List<String> allowedExtras(FreightOrderType type, boolean emptyContainer, boolean hasCargoValue) {
        List<String> out = new ArrayList<>();
        if (type == null) return out;
        switch (type) {
            case CONTAINER -> {
                out.add("LOADING_UNLOADING");
                if (!emptyContainer) out.add("HELPERS");
                out.add("EMERGENCY");
                if (!emptyContainer && hasCargoValue) out.add("INSURANCE");
            }
            case BREAK_BULK -> {
                out.addAll(List.of("HELPERS", "WORKERS", "LOADING_UNLOADING", "EMERGENCY"));
                if (hasCargoValue) out.add("INSURANCE");
            }
            case BULK_MATERIAL -> out.addAll(List.of("WORKERS", "EMERGENCY"));
            case PARCEL -> {
                out.add("EMERGENCY");
                if (hasCargoValue) out.add("INSURANCE");
            }
            default -> { }
        }
        return out;
    }

    /** The waiting-time rules, announced to the customer before and after he confirms. */
    public CustomerFreightOrderDTO.WaitingInfo waitingInfo(FreightPricingSetting rules) {
        CustomerFreightOrderDTO.WaitingInfo w = new CustomerFreightOrderDTO.WaitingInfo();
        w.setPickupFreeMinutes(rules.getPickupFreeMinutes());
        w.setPickupPerMinute(rules.getPickupWaitingPerMinute());
        w.setDeliveryFreeMinutes(rules.getDeliveryFreeMinutes());
        w.setDeliveryPerMinute(rules.getDeliveryWaitingPerMinute());
        w.setMaxMinutes(rules.getWaitingMaxMinutes());
        return w;
    }

    /** Replaces the estimate lines of an order (lines added after placement, like waiting time, are kept). */
    @Transactional
    public void saveLines(FreightOrder order, EstimateResponse estimate) {
        chargeRepository.deleteEstimateLines(order.getRecordId());
        int i = 0;
        for (ChargeLine l : estimate.getLines()) {
            FreightOrderCharge c = new FreightOrderCharge();
            c.setFreightOrder(order);
            c.setCode(l.getCode());
            c.setLabel(l.getLabel());
            c.setQuantity(l.getQuantity());
            c.setUnitPrice(l.getUnitPrice());
            c.setAmount(l.getAmount());
            c.setTaxable(l.isTaxable());
            c.setActual(false);
            c.setSortOrder(i++);
            chargeRepository.save(c);
        }
    }

    @Transactional(readOnly = true)
    public List<ChargeLine> lines(FreightOrder order) {
        List<ChargeLine> out = new ArrayList<>();
        for (FreightOrderCharge c : chargeRepository.findByFreightOrder_RecordIdOrderBySortOrderAscRecordIdAsc(order.getRecordId())) {
            ChargeLine l = new ChargeLine();
            l.setCode(c.getCode());
            l.setLabel(c.getLabel());
            l.setQuantity(c.getQuantity());
            l.setUnitPrice(c.getUnitPrice());
            l.setAmount(c.getAmount());
            l.setTaxable(Boolean.TRUE.equals(c.getTaxable()));
            l.setActual(Boolean.TRUE.equals(c.getActual()));
            out.add(l);
        }
        return out;
    }

    // ---------------------------------------------------------------- admin rates

    @Transactional(readOnly = true)
    public com.bt.fretchain.primary.dto.FinanceDTO.FreightRates getRates() {
        FreightPricingSetting r = settingRepository.findTopByOrderByRecordIdAsc().orElseGet(FreightPricingSetting::new);
        com.bt.fretchain.primary.dto.FinanceDTO.FreightRates d = new com.bt.fretchain.primary.dto.FinanceDTO.FreightRates();
        d.setInsurancePercentage(systemPricingRepository.findTopByOrderByRecordIdAsc().map(SystemPricing::getInsurancePercentage).orElse(null));
        d.setInsuranceMinCharge(r.getInsuranceMinCharge()); d.setHelperFee(r.getHelperFee()); d.setLoadingUnloadingFee(r.getLoadingUnloadingFee());
        d.setLabourPerWorkerFee(r.getLabourPerWorkerFee()); d.setLabourHourlyRate(r.getLabourHourlyRate());
        d.setForkliftFee(r.getForkliftFee()); d.setForkliftUnit(r.getForkliftUnit()); d.setCraneFee(r.getCraneFee()); d.setCraneUnit(r.getCraneUnit());
        d.setTrolleyFee(r.getTrolleyFee()); d.setTrolleyUnit(r.getTrolleyUnit());
        d.setPickupFreeMinutes(r.getPickupFreeMinutes()); d.setPickupWaitingPerMinute(r.getPickupWaitingPerMinute());
        d.setDeliveryFreeMinutes(r.getDeliveryFreeMinutes()); d.setDeliveryWaitingPerMinute(r.getDeliveryWaitingPerMinute()); d.setWaitingMaxMinutes(r.getWaitingMaxMinutes());
        d.setDangerousGoodsSurcharge(r.getDangerousGoodsSurcharge()); d.setTemperatureSurcharge(r.getTemperatureSurcharge());
        d.setNightSurchargePercent(r.getNightSurchargePercent()); d.setNightStartHour(r.getNightStartHour()); d.setNightEndHour(r.getNightEndHour());
        d.setEmergencySurchargePercent(r.getEmergencySurchargePercent());
        CancelRules c = cancelRules(r);       // the form shows the values in force, so the standard ones are visible
        d.setCancelFreeMinutes(c.freeMinutes()); d.setCancelFreeScheduledHours(c.freeScheduledHours());
        d.setCancelFeeAssigned(c.feeAssigned()); d.setCancelFeeOnTheWay(c.feeOnTheWay()); d.setCancelFeeAtPickupPercent(c.feeAtPickupPercent());
        return d;
    }

    /** The admin saves the whole form: an empty rate means "not charged". */
    @Transactional
    public com.bt.fretchain.primary.dto.FinanceDTO.FreightRates updateRates(com.bt.fretchain.primary.dto.FinanceDTO.FreightRates d, SystemUser actor) {
        FreightPricingSetting r = settingRepository.findTopByOrderByRecordIdAsc().orElseGet(FreightPricingSetting::new);
        for (BigDecimal m : new BigDecimal[]{d.getInsuranceMinCharge(), d.getHelperFee(), d.getLoadingUnloadingFee(), d.getLabourPerWorkerFee(), d.getLabourHourlyRate(),
                d.getForkliftFee(), d.getCraneFee(), d.getTrolleyFee(), d.getPickupWaitingPerMinute(), d.getDeliveryWaitingPerMinute(),
                d.getDangerousGoodsSurcharge(), d.getTemperatureSurcharge()}) {
            if (m != null && m.signum() < 0) throw new BadRequestException("finance.amount.invalid");
        }
        for (BigDecimal m : new BigDecimal[]{d.getCancelFeeAssigned(), d.getCancelFeeOnTheWay()}) {
            if (m != null && m.signum() < 0) throw new BadRequestException("finance.amount.invalid");
        }
        if (d.getCancelFeeAtPickupPercent() != null && (d.getCancelFeeAtPickupPercent().signum() < 0 || d.getCancelFeeAtPickupPercent().compareTo(BigDecimal.valueOf(100)) > 0)) throw new BadRequestException("discount.percentage.invalid");
        for (BigDecimal pct : new BigDecimal[]{d.getNightSurchargePercent(), d.getEmergencySurchargePercent()}) {
            if (pct != null && (pct.signum() < 0 || pct.compareTo(BigDecimal.valueOf(1000)) > 0)) throw new BadRequestException("discount.percentage.invalid");
        }
        for (Integer h : new Integer[]{d.getNightStartHour(), d.getNightEndHour()}) {
            if (h != null && (h < 0 || h > 23)) throw new BadRequestException("freight.hour.invalid");
        }
        for (Integer m : new Integer[]{d.getPickupFreeMinutes(), d.getDeliveryFreeMinutes(), d.getWaitingMaxMinutes(), d.getCancelFreeMinutes(), d.getCancelFreeScheduledHours()}) {
            if (m != null && m < 0) throw new BadRequestException("finance.amount.invalid");
        }
        if (d.getInsurancePercentage() != null && (d.getInsurancePercentage().signum() < 0 || d.getInsurancePercentage().compareTo(BigDecimal.valueOf(100)) > 0)) throw new BadRequestException("discount.percentage.invalid");
        SystemPricing sp = systemPricingRepository.findTopByOrderByRecordIdAsc().orElseGet(SystemPricing::new);
        sp.setInsurancePercentage(d.getInsurancePercentage() == null ? BigDecimal.ZERO : d.getInsurancePercentage());
        sp.setModifiedBy(actor.getRecordId());
        systemPricingRepository.save(sp);
        r.setInsuranceMinCharge(d.getInsuranceMinCharge()); r.setHelperFee(d.getHelperFee()); r.setLoadingUnloadingFee(d.getLoadingUnloadingFee());
        r.setLabourPerWorkerFee(d.getLabourPerWorkerFee()); r.setLabourHourlyRate(d.getLabourHourlyRate());
        r.setForkliftFee(d.getForkliftFee()); r.setForkliftUnit(d.getForkliftUnit() == null ? com.bt.fretchain.primary.pojo.enums.ChargeUnit.PER_INTERVENTION : d.getForkliftUnit());
        r.setCraneFee(d.getCraneFee()); r.setCraneUnit(d.getCraneUnit() == null ? com.bt.fretchain.primary.pojo.enums.ChargeUnit.PER_INTERVENTION : d.getCraneUnit());
        r.setTrolleyFee(d.getTrolleyFee()); r.setTrolleyUnit(d.getTrolleyUnit() == null ? com.bt.fretchain.primary.pojo.enums.ChargeUnit.PER_INTERVENTION : d.getTrolleyUnit());
        r.setPickupFreeMinutes(d.getPickupFreeMinutes()); r.setPickupWaitingPerMinute(d.getPickupWaitingPerMinute());
        r.setDeliveryFreeMinutes(d.getDeliveryFreeMinutes()); r.setDeliveryWaitingPerMinute(d.getDeliveryWaitingPerMinute()); r.setWaitingMaxMinutes(d.getWaitingMaxMinutes());
        r.setDangerousGoodsSurcharge(d.getDangerousGoodsSurcharge()); r.setTemperatureSurcharge(d.getTemperatureSurcharge());
        r.setNightSurchargePercent(d.getNightSurchargePercent()); r.setNightStartHour(d.getNightStartHour()); r.setNightEndHour(d.getNightEndHour());
        r.setEmergencySurchargePercent(d.getEmergencySurchargePercent());
        r.setCancelFreeMinutes(d.getCancelFreeMinutes()); r.setCancelFreeScheduledHours(d.getCancelFreeScheduledHours());
        r.setCancelFeeAssigned(d.getCancelFeeAssigned()); r.setCancelFeeOnTheWay(d.getCancelFeeOnTheWay()); r.setCancelFeeAtPickupPercent(d.getCancelFeeAtPickupPercent());
        if (r.getRecordId() == null) r.setCreatedBy(actor.getRecordId());
        r.setModifiedBy(actor.getRecordId());
        settingRepository.save(r);
        return getRates();
    }

    // ---------------------------------------------------------------- helpers

    private static Fare fare(VehicleCategory vc) {
        return new Fare(vc.getBaseCharges(), vc.getBaseFare(), vc.getBaseKm(), vc.getPerKmFare(), vc.getMultiDropCharges());
    }

    private static BigDecimal sum(Result r, String... codes) {
        BigDecimal s = BigDecimal.ZERO;
        for (FreightPriceCalculator.Line l : r.lines()) {
            for (String c : codes) if (c.equals(l.code())) s = s.add(l.amount());
        }
        return s;
    }

    private static boolean isNight(LocalDateTime t, FreightPricingSetting r) {
        if (r.getNightStartHour() == null || r.getNightEndHour() == null) return false;
        int h = t.getHour(), a = r.getNightStartHour(), b = r.getNightEndHour();
        return a <= b ? (h >= a && h < b) : (h >= a || h < b);
    }

    private static void copy(FreightPricingSetting from, FreightPricingSetting to) {
        to.setInsuranceMinCharge(from.getInsuranceMinCharge());
        to.setHelperFee(from.getHelperFee());
        to.setLoadingUnloadingFee(from.getLoadingUnloadingFee());
        to.setLabourPerWorkerFee(from.getLabourPerWorkerFee());
        to.setLabourHourlyRate(from.getLabourHourlyRate());
        to.setForkliftFee(from.getForkliftFee());
        to.setForkliftUnit(from.getForkliftUnit());
        to.setCraneFee(from.getCraneFee());
        to.setCraneUnit(from.getCraneUnit());
        to.setTrolleyFee(from.getTrolleyFee());
        to.setTrolleyUnit(from.getTrolleyUnit());
        to.setPickupFreeMinutes(from.getPickupFreeMinutes());
        to.setPickupWaitingPerMinute(from.getPickupWaitingPerMinute());
        to.setDeliveryFreeMinutes(from.getDeliveryFreeMinutes());
        to.setDeliveryWaitingPerMinute(from.getDeliveryWaitingPerMinute());
        to.setWaitingMaxMinutes(from.getWaitingMaxMinutes());
        to.setDangerousGoodsSurcharge(from.getDangerousGoodsSurcharge());
        to.setTemperatureSurcharge(from.getTemperatureSurcharge());
        to.setNightSurchargePercent(from.getNightSurchargePercent());
        to.setNightStartHour(from.getNightStartHour());
        to.setNightEndHour(from.getNightEndHour());
        to.setEmergencySurchargePercent(from.getEmergencySurchargePercent());
        to.setCancelFreeMinutes(from.getCancelFreeMinutes());
        to.setCancelFreeScheduledHours(from.getCancelFreeScheduledHours());
        to.setCancelFeeAssigned(from.getCancelFeeAssigned());
        to.setCancelFeeOnTheWay(from.getCancelFeeOnTheWay());
        to.setCancelFeeAtPickupPercent(from.getCancelFeeAtPickupPercent());
    }

    /** What a customer pays to cancel once a driver is assigned. A setting left empty uses the standard value; 0 means no fee. */
    public record CancelRules(int freeMinutes, int freeScheduledHours, BigDecimal feeAssigned, BigDecimal feeOnTheWay, BigDecimal feeAtPickupPercent) { }

    public CancelRules cancelRules() {
        return cancelRules(settingRepository.findTopByOrderByRecordIdAsc().orElseGet(FreightPricingSetting::new));
    }

    private static CancelRules cancelRules(FreightPricingSetting r) {
        return new CancelRules(
                r.getCancelFreeMinutes() == null ? 5 : r.getCancelFreeMinutes(),
                r.getCancelFreeScheduledHours() == null ? 2 : r.getCancelFreeScheduledHours(),
                r.getCancelFeeAssigned() == null ? BigDecimal.valueOf(1000) : r.getCancelFeeAssigned(),
                r.getCancelFeeOnTheWay() == null ? BigDecimal.valueOf(2000) : r.getCancelFeeOnTheWay(),
                r.getCancelFeeAtPickupPercent() == null ? BigDecimal.valueOf(25) : r.getCancelFeeAtPickupPercent());
    }
}
