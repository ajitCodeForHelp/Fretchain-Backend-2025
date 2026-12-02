package com.bt.fretchain.primary.pojo;

import com.bt.fretchain.primary.pojo.enums.CouponDiscountType;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.LinkedHashSet;
import java.util.Set;

@Entity
@Table(name = "coupons")
@Getter
@Setter
public class Coupon extends BaseEntity {

    @Column(name = "coupon_code", nullable = false, unique = true, length = 50)
    private String couponCode;

    @Column(name = "title_en", length = 200)
    private String titleEn;

    @Column(name = "title_fr", length = 200)
    private String titleFr;

    @Column(name = "description_en", length = 500)
    private String descriptionEn;

    @Column(name = "description_fr", length = 500)
    private String descriptionFr;

    @Enumerated(EnumType.STRING)
    @Column(name = "discount_type", nullable = false, length = 30)
    private CouponDiscountType discountType;

    @Column(name = "discount_value", precision = 12, scale = 2)
    private BigDecimal discountValue;

    @Column(name = "max_discount_amount", precision = 12, scale = 2)
    private BigDecimal maxDiscountAmount;

    @Column(name = "minimum_order_amount", precision = 12, scale = 2)
    private BigDecimal minimumOrderAmount;

    @Column(name = "usage_limit")
    private Integer usageLimit;

    @Column(name = "used_count")
    private Integer usedCount = 0;

    @Column(name = "per_customer_limit")
    private Integer perCustomerLimit = 1;

    @Column(name = "start_date")
    private LocalDateTime startDate;

    @Column(name = "end_date")
    private LocalDateTime endDate;

    /**
     * Which orders the coupon works for: FREIGHT, SHOP_DELIVERY (shop orders), FOOD_DELIVERY (restaurant orders).
     * Empty = every type. A coupon owned by a store (shop / restaurant below) works only for that store's orders.
     */
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "coupon_applies_to", joinColumns = @JoinColumn(name = "coupon_id"))
    @Enumerated(EnumType.STRING)
    @Column(name = "service", length = 30)
    private Set<com.bt.fretchain.primary.pojo.enums.DeliveryService> appliesTo = new LinkedHashSet<>();

    /** Set when a shop created the coupon: it works for this shop only (and the shop funds the discount). */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "shop_id")
    private ShopMaster shop;

    /** Set when a restaurant created the coupon: it works for this restaurant only. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "restaurant_id")
    private RestaurantMaster restaurant;

    /** Who pays for the discount. Null = the platform rule (Finance settings); a store's own coupon is always paid by the store. */
    @Enumerated(EnumType.STRING)
    @Column(name = "funded_by", length = 15)
    private com.bt.fretchain.primary.pojo.enums.CouponFunding fundedBy;

    /** With SHARED: the percentage of the discount the store bears. Null = the platform rule. */
    @Column(name = "store_share_percent", precision = 5, scale = 2)
    private BigDecimal storeSharePercent;

    public boolean ownedByStore() {
        return shop != null || restaurant != null;
    }

    public boolean appliesTo(com.bt.fretchain.primary.pojo.enums.DeliveryService service) {
        return appliesTo == null || appliesTo.isEmpty() || appliesTo.contains(service);
    }
}
