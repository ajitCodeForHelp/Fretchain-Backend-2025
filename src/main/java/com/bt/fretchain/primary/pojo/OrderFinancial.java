package com.bt.fretchain.primary.pojo;

import com.bt.fretchain.primary.pojo.enums.CouponFunding;
import com.bt.fretchain.primary.pojo.enums.DeliveryProvider;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * The money of one order, frozen when the order is placed (prices, VAT, coupon, the percentages in force) and completed when
 * the order is delivered (who delivered, who got what). Reports and payouts read these rows, never recalculate.
 */
@Entity
@Table(name = "order_financials", uniqueConstraints = @UniqueConstraint(name = "uk_of_order", columnNames = {"order_type", "order_uuid"}),
        indexes = @Index(name = "idx_of_settled", columnList = "settled"))
@Getter
@Setter
public class OrderFinancial extends BaseEntity {

    @Column(name = "order_type", nullable = false, length = 15)
    private String orderType;                    // STORE | FREIGHT

    @Column(name = "order_uuid", nullable = false, length = 64)
    private String orderUuid;

    @Column(name = "order_number", length = 40)
    private String orderNumber;

    @Column(name = "store_type", length = 15)
    private String storeType;                    // SHOP | RESTAURANT

    // ---- what the customer pays
    @Column(name = "item_total", precision = 14, scale = 2) private BigDecimal itemTotal = BigDecimal.ZERO;
    @Column(name = "delivery_fee", precision = 14, scale = 2) private BigDecimal deliveryFee = BigDecimal.ZERO;
    @Column(name = "vat_percent", precision = 6, scale = 3) private BigDecimal vatPercent = BigDecimal.ZERO;
    @Column(name = "vat_amount", precision = 14, scale = 2) private BigDecimal vatAmount = BigDecimal.ZERO;
    @Column(name = "coupon_discount", precision = 14, scale = 2) private BigDecimal couponDiscount = BigDecimal.ZERO;
    @Column(name = "grand_total", precision = 14, scale = 2) private BigDecimal grandTotal = BigDecimal.ZERO;

    // ---- who bears the coupon
    @Enumerated(EnumType.STRING)
    @Column(name = "coupon_funded_by", length = 15) private CouponFunding couponFundedBy;
    @Column(name = "coupon_store_borne", precision = 14, scale = 2) private BigDecimal couponStoreBorne = BigDecimal.ZERO;
    @Column(name = "coupon_platform_borne", precision = 14, scale = 2) private BigDecimal couponPlatformBorne = BigDecimal.ZERO;

    // ---- the percentages in force at placement
    @Column(name = "item_commission_percent", precision = 5, scale = 2) private BigDecimal itemCommissionPercent = BigDecimal.ZERO;
    @Column(name = "independent_commission_percent", precision = 5, scale = 2) private BigDecimal independentCommissionPercent;
    @Column(name = "fleet_commission_percent", precision = 5, scale = 2) private BigDecimal fleetCommissionPercent;
    @Column(name = "store_driver_commission_percent", precision = 5, scale = 2) private BigDecimal storeDriverCommissionPercent;
    @Column(name = "freight_commission_percent", precision = 5, scale = 2) private BigDecimal freightCommissionPercent;
    @Column(name = "hold_hours") private Integer holdHours = 0;

    // ---- item side (known at placement)
    @Column(name = "item_commission", precision = 14, scale = 2) private BigDecimal itemCommission = BigDecimal.ZERO;
    @Column(name = "store_earning", precision = 14, scale = 2) private BigDecimal storeEarning = BigDecimal.ZERO;

    // ---- delivery side (known when delivered)
    @Enumerated(EnumType.STRING)
    @Column(name = "delivery_provider", length = 25) private DeliveryProvider deliveryProvider;
    @Column(name = "delivery_commission_percent", precision = 5, scale = 2) private BigDecimal deliveryCommissionPercent;
    @Column(name = "delivery_commission", precision = 14, scale = 2) private BigDecimal deliveryCommission = BigDecimal.ZERO;
    @Column(name = "delivery_earning", precision = 14, scale = 2) private BigDecimal deliveryEarning = BigDecimal.ZERO;
    @Column(name = "cash_collected", precision = 14, scale = 2) private BigDecimal cashCollected = BigDecimal.ZERO;

    @Column(name = "settled") private Boolean settled = false;
    @Column(name = "settled_at") private LocalDateTime settledAt;
}
