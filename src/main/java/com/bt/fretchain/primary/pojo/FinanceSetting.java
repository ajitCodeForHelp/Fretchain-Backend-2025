package com.bt.fretchain.primary.pojo;

import com.bt.fretchain.primary.pojo.enums.CouponFunding;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;

/**
 * Commission, coupon-cost and wallet rules (one row, edited by the admin). VAT itself stays in SystemPricing.taxPercentage.
 * Percentages are 0-100. The values below are the client's defaults; every order freezes the values in force when it is placed.
 */
@Entity
@Table(name = "finance_settings")
@Getter
@Setter
public class FinanceSetting extends BaseEntity {

    // ---- commission on item sales (a shop / restaurant can override its own percentage)
    @Column(name = "shop_commission_percent", precision = 5, scale = 2)
    private BigDecimal shopCommissionPercent = new BigDecimal("5");

    @Column(name = "restaurant_commission_percent", precision = 5, scale = 2)
    private BigDecimal restaurantCommissionPercent = new BigDecimal("10");

    // ---- Fretchain's commission on delivery charges, by who delivers
    @Column(name = "independent_driver_commission_percent", precision = 5, scale = 2)
    private BigDecimal independentDriverCommissionPercent = new BigDecimal("30");

    @Column(name = "fleet_owner_commission_percent", precision = 5, scale = 2)
    private BigDecimal fleetOwnerCommissionPercent = new BigDecimal("20");

    @Column(name = "store_driver_commission_percent", precision = 5, scale = 2)
    private BigDecimal storeDriverCommissionPercent = new BigDecimal("10");

    /** Fretchain's commission on freight delivery charges. */
    @Column(name = "freight_commission_percent", precision = 5, scale = 2)
    private BigDecimal freightCommissionPercent = new BigDecimal("10");

    // ---- coupons
    @Enumerated(EnumType.STRING)
    @Column(name = "coupon_funded_by", length = 15)
    private CouponFunding couponFundedBy = CouponFunding.PLATFORM;

    /** With SHARED: the percentage of the discount the store bears (the rest is Fretchain's). */
    @Column(name = "coupon_store_share_percent", precision = 5, scale = 2)
    private BigDecimal couponStoreSharePercent = new BigDecimal("50");

    // ---- VAT
    /** false: VAT is charged on the delivery charges only (item prices are tax-inclusive); true: on items too. */
    @Column(name = "vat_on_items")
    private Boolean vatOnItems = false;

    // ---- shop / food delivery fee
    /** The vehicle category whose fares price every shop / restaurant delivery (e.g. Bike). Null = each store's flat fee. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "store_delivery_category_id")
    private VehicleCategory storeDeliveryCategory;

    // ---- wallets
    /** Hours earnings stay in Pending before they become Available (0 = available at once). */
    @Column(name = "settlement_hold_hours")
    private Integer settlementHoldHours = 0;

    @Column(name = "min_withdrawal_amount", precision = 12, scale = 2)
    private BigDecimal minWithdrawalAmount = new BigDecimal("1000");
}
