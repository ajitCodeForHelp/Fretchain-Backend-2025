package com.bt.fretchain.primary.finance;

import com.bt.fretchain.primary.pojo.enums.CouponFunding;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * The money rules in one place, free of database code so they can be tested alone. XAF has no cents: every amount is rounded
 * to a whole franc (half up) and the shares of one amount always add up exactly (the second share is "the rest").
 */
public final class FinanceCalculator {

    private FinanceCalculator() {
    }

    public static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    /** Whole francs, half up. */
    public static BigDecimal xaf(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v.setScale(0, RoundingMode.HALF_UP);
    }

    public static BigDecimal percentOf(BigDecimal amount, BigDecimal percent) {
        if (amount == null || percent == null) return BigDecimal.ZERO;
        return xaf(amount.multiply(percent).divide(HUNDRED, 6, RoundingMode.HALF_UP));
    }

    /** Delivery fee of a vehicle category: Base Charges + Base Fare + (distance beyond Base KM) x Per KM Fare. */
    public static BigDecimal deliveryFee(BigDecimal baseCharges, BigDecimal baseFare, Double baseKm, BigDecimal perKmFare, Double distanceKm) {
        BigDecimal fee = nz(baseCharges).add(nz(baseFare));
        // exact decimal arithmetic: 4.35 - 2 must be 2.35, not 2.3499999 (that would round the fee down a franc)
        BigDecimal base = baseKm == null ? BigDecimal.ZERO : BigDecimal.valueOf(baseKm);
        if (distanceKm != null && perKmFare != null && BigDecimal.valueOf(distanceKm).compareTo(base) > 0) {
            fee = fee.add(perKmFare.multiply(BigDecimal.valueOf(distanceKm).subtract(base)));
        }
        return xaf(fee);
    }

    /** VAT on the taxable amount (delivery charges, plus the items when the admin chose so). */
    public static BigDecimal vat(BigDecimal itemTotal, BigDecimal deliveryFee, BigDecimal vatPercent, boolean onItems) {
        BigDecimal base = nz(deliveryFee).add(onItems ? nz(itemTotal) : BigDecimal.ZERO);
        return percentOf(base, vatPercent);
    }

    /** Who bears how much of a coupon discount. */
    public record CouponCost(BigDecimal storeBorne, BigDecimal platformBorne) {
    }

    public static CouponCost couponCost(BigDecimal discount, CouponFunding fundedBy, BigDecimal storeSharePercent) {
        BigDecimal d = nz(discount);
        BigDecimal store = switch (fundedBy == null ? CouponFunding.PLATFORM : fundedBy) {
            case STORE -> d;
            case SHARED -> percentOf(d, storeSharePercent == null ? BigDecimal.ZERO : storeSharePercent).min(d);
            default -> BigDecimal.ZERO;
        };
        return new CouponCost(store, d.subtract(store));
    }

    /** Item sales: Fretchain's commission and what the store earns. */
    public record ItemSplit(BigDecimal commission, BigDecimal storeEarning) {
    }

    /** The commission is taken on the item total after the part of the coupon the store bears. */
    public static ItemSplit itemSplit(BigDecimal itemTotal, BigDecimal storeBorne, BigDecimal commissionPercent) {
        BigDecimal base = nz(itemTotal).subtract(nz(storeBorne)).max(BigDecimal.ZERO);
        BigDecimal commission = percentOf(base, commissionPercent);
        return new ItemSplit(commission, base.subtract(commission));
    }

    /** Delivery charges: Fretchain's commission and the provider's share. */
    public record DeliverySplit(BigDecimal commission, BigDecimal earning) {
    }

    public static DeliverySplit deliverySplit(BigDecimal deliveryFee, BigDecimal commissionPercent) {
        BigDecimal fee = nz(deliveryFee);
        BigDecimal commission = percentOf(fee, commissionPercent);
        return new DeliverySplit(commission, fee.subtract(commission));
    }

    private static BigDecimal nz(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }
}
