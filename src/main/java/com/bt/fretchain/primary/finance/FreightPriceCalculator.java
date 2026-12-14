package com.bt.fretchain.primary.finance;

import com.bt.fretchain.exception.BadRequestException;
import com.bt.fretchain.primary.pojo.FreightPricingSetting;
import com.bt.fretchain.primary.pojo.enums.ChargeUnit;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import static com.bt.fretchain.primary.finance.FinanceCalculator.percentOf;
import static com.bt.fretchain.primary.finance.FinanceCalculator.xaf;

/**
 * The freight price as itemized lines (no database code, so it can be tested alone).
 *
 *   Transport     = Base Charges + Base Fare + (distance beyond Base KM) x Per KM Fare   (+ Multi Drop x extra drops)
 *   Mineral       = for each truck line: (that truck category's transport for the distance) x trips
 *   Insurance     = max(minimum, declared cargo value x insurance %)           (not taxed, not commissionable)
 *   Helpers       = helpers x fee per helper;  Loading/unloading = fee per operation
 *   Equipment     = fee per intervention, or fee x hours (forklift, crane, trolley)
 *   Labour        = workers x fee per worker;  extended handling = hours x workers x hourly rate
 *   Surcharges    = dangerous goods, temperature (fixed), night / emergency (% of transport)
 *   VAT           = VAT % x every line except the insurance premium
 * Waiting time is not here: it is measured at the pickup and delivery and added as actual lines when the delivery is done.
 */
public final class FreightPriceCalculator {

    private FreightPriceCalculator() {
    }

    /** Transport fares of one vehicle category. */
    public record Fare(BigDecimal baseCharges, BigDecimal baseFare, Double baseKm, BigDecimal perKmFare, BigDecimal multiDropCharge) {
    }

    /** One truck of a mineral / bulk order: its own category (so its own rate) and its own number of trips. */
    public record Truck(String label, Fare fare, int trips) {
    }

    public record Input(
            boolean mineral, Fare fare, Double distanceKm, int dropCount, BigDecimal multiDropCharge, List<Truck> trucks,
            boolean insuranceChosen, boolean insuranceRequired, BigDecimal cargoValue, BigDecimal insurancePercent,
            int helpers, boolean loadingUnloading, int workers, double handlingHours,
            boolean forklift, boolean crane, boolean trolley, double forkliftHours, double craneHours, double trolleyHours,
            boolean dangerousGoods, boolean temperatureSensitive, boolean emergency, boolean nightPickup,
            BigDecimal vatPercent, FreightPricingSetting rules,
            /** Mineral / bulk: on how many trips the people-based extras (helpers, workers, loading help, extra handling) are needed (all trips when it equals the number of trips). */
            int labourTrips) {
    }

    public record Line(String code, String label, BigDecimal quantity, BigDecimal unitPrice, BigDecimal amount, boolean taxable) {
    }

    public record Result(List<Line> lines, BigDecimal subTotal, BigDecimal taxableBase, BigDecimal vat, BigDecimal total, boolean insured) {
    }

    public static Result price(Input in) {
        FreightPricingSetting r = in.rules() == null ? new FreightPricingSetting() : in.rules();
        List<Line> lines = new ArrayList<>();
        BigDecimal transportTotal = BigDecimal.ZERO;

        // ---- transport
        int extraDropCount = Math.max(0, in.dropCount() - 1);
        if (in.mineral() && in.trucks() != null && !in.trucks().isEmpty()) {
            int n = 0;
            BigDecimal dropAmount = BigDecimal.ZERO;
            int dropUnits = 0;
            for (Truck t : in.trucks()) {
                n++;
                int trips = Math.max(0, t.trips());
                BigDecimal unit = fee(t.fare(), in.distanceKm());
                BigDecimal amount = unit.multiply(BigDecimal.valueOf(trips));
                if (amount.signum() > 0) {
                    lines.add(new Line("TRUCK_TRIPS", "Truck " + n + ": " + t.label() + " x " + trips + (trips == 1 ? " trip" : " trips"),
                            BigDecimal.valueOf(trips), unit, amount, true));
                    transportTotal = transportTotal.add(amount);
                }
                // every trip serves all the drop points, so every trip carries the extra-stop charge of its truck's category
                if (extraDropCount > 0 && t.fare() != null && t.fare().multiDropCharge() != null && t.fare().multiDropCharge().signum() > 0) {
                    dropAmount = dropAmount.add(t.fare().multiDropCharge().multiply(BigDecimal.valueOf((long) extraDropCount * trips)));
                    dropUnits += extraDropCount * trips;
                }
            }
            if (dropAmount.signum() > 0) {
                BigDecimal a = xaf(dropAmount);
                lines.add(new Line("MULTI_DROP", "Extra drop-off points (" + extraDropCount + (extraDropCount == 1 ? " extra stop" : " extra stops") + " on every trip)",
                        BigDecimal.valueOf(dropUnits), xaf(dropAmount.divide(BigDecimal.valueOf(dropUnits), 2, java.math.RoundingMode.HALF_UP)), a, true));
                transportTotal = transportTotal.add(a);
            }
        } else {
            BigDecimal transport = fee(in.fare(), in.distanceKm());
            if (transport.signum() > 0) {
                lines.add(new Line("TRANSPORT", "Transport" + (in.distanceKm() == null ? "" : " (" + trim(in.distanceKm()) + " km)"),
                        BigDecimal.ONE, transport, transport, true));
                transportTotal = transport;
            }
            int extraDrops = Math.max(0, in.dropCount() - 1);
            if (extraDrops > 0 && in.multiDropCharge() != null && in.multiDropCharge().signum() > 0) {
                BigDecimal a = xaf(in.multiDropCharge().multiply(BigDecimal.valueOf(extraDrops)));
                lines.add(new Line("MULTI_DROP", "Extra drop-off points", BigDecimal.valueOf(extraDrops), in.multiDropCharge(), a, true));
                transportTotal = transportTotal.add(a);
            }
        }

        // ---- helpers and handling
        // On a mineral / bulk order the people-based extras are needed on every trip (or on the first N trips the customer chose)
        int lt = Math.max(1, in.labourTrips());
        String perTrip = lt > 1 ? " x " + lt + " trips" : "";
        if (in.helpers() > 0 && pos(r.getHelperFee())) {
            lines.add(line("HELPERS", "Helpers" + (lt > 1 ? " (" + in.helpers() + perTrip + ")" : ""), in.helpers() * lt, r.getHelperFee()));
        }
        if (in.loadingUnloading() && pos(r.getLoadingUnloadingFee())) {
            lines.add(line("LOADING_UNLOADING", "Loading and unloading assistance" + (lt > 1 ? " (" + lt + " trips)" : ""), lt, r.getLoadingUnloadingFee()));
        }
        if (in.workers() > 0 && pos(r.getLabourPerWorkerFee())) {
            lines.add(line("LABOUR", "Manual labour" + (lt > 1 ? " (" + in.workers() + perTrip + ")" : ""), in.workers() * lt, r.getLabourPerWorkerFee()));
        }
        if (in.handlingHours() > 0 && pos(r.getLabourHourlyRate())) {
            double qty = in.handlingHours() * Math.max(1, in.workers()) * lt;
            lines.add(new Line("EXTENDED_HANDLING", "Extended handling time (" + trim(in.handlingHours()) + " h" + (in.workers() > 1 ? " x " + in.workers() + " workers" : "") + perTrip + ")",
                    BigDecimal.valueOf(qty), r.getLabourHourlyRate(), xaf(r.getLabourHourlyRate().multiply(BigDecimal.valueOf(qty))), true));
        }
        // ---- equipment
        equipment(lines, in.forklift(), "FORKLIFT", "Forklift", r.getForkliftFee(), r.getForkliftUnit(), in.forkliftHours());
        equipment(lines, in.crane(), "CRANE", "Crane", r.getCraneFee(), r.getCraneUnit(), in.craneHours());
        equipment(lines, in.trolley(), "TROLLEY", "Trolley", r.getTrolleyFee(), r.getTrolleyUnit(), in.trolleyHours());

        // ---- surcharges
        if (in.dangerousGoods() && pos(r.getDangerousGoodsSurcharge())) {
            lines.add(line("DANGEROUS_GOODS", "Dangerous goods handling", 1, r.getDangerousGoodsSurcharge()));
        }
        if (in.temperatureSensitive() && pos(r.getTemperatureSurcharge())) {
            lines.add(line("TEMPERATURE", "Temperature-controlled cargo", 1, r.getTemperatureSurcharge()));
        }
        if (in.nightPickup() && pos(r.getNightSurchargePercent()) && transportTotal.signum() > 0) {
            BigDecimal a = percentOf(transportTotal, r.getNightSurchargePercent());
            lines.add(new Line("NIGHT", "Night transport (" + trim(r.getNightSurchargePercent()) + "%)", BigDecimal.ONE, a, a, true));
        }
        if (in.emergency() && pos(r.getEmergencySurchargePercent()) && transportTotal.signum() > 0) {
            BigDecimal a = percentOf(transportTotal, r.getEmergencySurchargePercent());
            lines.add(new Line("EMERGENCY", "Emergency transport (" + trim(r.getEmergencySurchargePercent()) + "%)", BigDecimal.ONE, a, a, true));
        }

        // ---- insurance: a percentage of the declared cargo value (never of the transport fare)
        boolean insured = in.insuranceChosen() || in.insuranceRequired();
        if (insured) {
            if (in.cargoValue() == null || in.cargoValue().signum() <= 0) {
                throw new BadRequestException("freight.cargovalue.required");
            }
            BigDecimal a = percentOf(in.cargoValue(), in.insurancePercent());
            if (r.getInsuranceMinCharge() != null && a.compareTo(r.getInsuranceMinCharge()) < 0 && (in.insurancePercent() != null && in.insurancePercent().signum() > 0)) {
                a = xaf(r.getInsuranceMinCharge());
            }
            if (a.signum() > 0) {
                lines.add(new Line("INSURANCE", "Insurance (" + (in.insurancePercent() == null ? "0" : trim(in.insurancePercent())) + "% of the declared value)",
                        BigDecimal.ONE, a, a, false));
            }
        }

        BigDecimal subTotal = BigDecimal.ZERO;
        BigDecimal taxable = BigDecimal.ZERO;
        for (Line l : lines) {
            subTotal = subTotal.add(l.amount());
            if (l.taxable()) taxable = taxable.add(l.amount());
        }
        BigDecimal vat = percentOf(taxable, in.vatPercent());
        return new Result(lines, subTotal, taxable, vat, subTotal.add(vat), insured);
    }

    /** Charge for waiting at ONE location: minutes beyond the free period, up to the cap. */
    public static BigDecimal waiting(Integer minutesWaited, Integer freeMinutes, BigDecimal perMinute, Integer maxMinutes) {
        if (minutesWaited == null || perMinute == null || perMinute.signum() <= 0) return BigDecimal.ZERO;
        int billable = Math.max(0, minutesWaited - (freeMinutes == null ? 0 : freeMinutes));
        if (maxMinutes != null && maxMinutes > 0) billable = Math.min(billable, maxMinutes);
        return xaf(perMinute.multiply(BigDecimal.valueOf(billable)));
    }

    private static void equipment(List<Line> lines, boolean needed, String code, String label, BigDecimal fee, ChargeUnit unit, double hours) {
        if (!needed || !pos(fee)) return;
        if (unit == ChargeUnit.PER_HOUR) {
            double h = Math.max(1, hours);
            lines.add(new Line(code, label + " (" + trim(h) + " h)", BigDecimal.valueOf(h), fee, xaf(fee.multiply(BigDecimal.valueOf(h))), true));
        } else {
            lines.add(line(code, label, 1, fee));
        }
    }

    private static Line line(String code, String label, int qty, BigDecimal unit) {
        return new Line(code, label, BigDecimal.valueOf(qty), unit, xaf(unit.multiply(BigDecimal.valueOf(qty))), true);
    }

    private static BigDecimal fee(Fare f, Double km) {
        if (f == null) return BigDecimal.ZERO;
        return FinanceCalculator.deliveryFee(f.baseCharges(), f.baseFare(), f.baseKm(), f.perKmFare(), km);
    }

    private static boolean pos(BigDecimal v) {
        return v != null && v.signum() > 0;
    }

    private static String trim(Number n) {
        BigDecimal b = n instanceof BigDecimal bd ? bd : BigDecimal.valueOf(n.doubleValue());
        return b.stripTrailingZeros().toPlainString();
    }
}
