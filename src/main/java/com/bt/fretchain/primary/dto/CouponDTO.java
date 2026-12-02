package com.bt.fretchain.primary.dto;

import com.bt.fretchain.primary.pojo.enums.CouponDiscountType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

public class CouponDTO {

    @Getter
    @Setter
    public static class SaveOrUpdate {

        @NotBlank(message = "Coupon code is required")
        private String couponCode;

        @NotBlank(message = "English title is required")
        private String titleEn;

        @NotBlank(message = "French title is required")
        private String titleFr;

        private String descriptionEn;

        private String descriptionFr;

        @NotNull(message = "Discount type is required")
        private CouponDiscountType discountType;

        @NotNull(message = "Discount value is required")
        private BigDecimal discountValue;

        private BigDecimal maxDiscountAmount;

        private BigDecimal minimumOrderAmount;

        private Integer usageLimit;

        private Integer perCustomerLimit;

        private LocalDateTime startDate;

        private LocalDateTime endDate;

        /** Order types the coupon works for (FREIGHT, SHOP_DELIVERY, FOOD_DELIVERY); empty = all. Ignored for store coupons. */
        private java.util.Set<com.bt.fretchain.primary.pojo.enums.DeliveryService> appliesTo = new java.util.LinkedHashSet<>();

        /** Who pays for the discount: PLATFORM, STORE or SHARED (null = the platform rule in Finance settings). Ignored for store coupons. */
        private com.bt.fretchain.primary.pojo.enums.CouponFunding fundedBy;
        /** With SHARED: the percentage the store bears. */
        private BigDecimal storeSharePercent;
    }

    @Getter
    @Setter
    public static class Detail extends BasicDto {

        private String couponCode;

        private String titleEn;

        private String titleFr;

        private String descriptionEn;

        private String descriptionFr;

        private CouponDiscountType discountType;

        private BigDecimal discountValue;

        private BigDecimal maxDiscountAmount;

        private BigDecimal minimumOrderAmount;

        private Integer usageLimit;

        private Integer usedCount;

        private Integer perCustomerLimit;

        private LocalDateTime startDate;

        private LocalDateTime endDate;

        private java.util.Set<com.bt.fretchain.primary.pojo.enums.DeliveryService> appliesTo;
        private com.bt.fretchain.primary.pojo.enums.CouponFunding fundedBy;
        private BigDecimal storeSharePercent;

        /** SHOP / RESTAURANT when a store owns the coupon, else null (a platform coupon). */
        private String storeType;
        private String storeUuid;
        private String storeName;
    }

    @Getter
    @Setter
    public static class ListOrSearchData extends BasePageRequest {

        private Filters filters;

        private DateFilter dateFilter;

        private SortRequest sort;
    }

    @Getter
    @Setter
    public static class Filters {

        private Boolean active;

        private CouponDiscountType discountType;
    }

    @Getter
    @Setter
    public static class DateFilter {

        private LocalDate from;

        private LocalDate to;
    }

    @Getter
    @Setter
    public static class SortRequest {

        private String field;

        private String direction;
    }
}