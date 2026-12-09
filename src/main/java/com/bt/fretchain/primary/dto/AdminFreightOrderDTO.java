package com.bt.fretchain.primary.dto;

import com.bt.fretchain.primary.pojo.enums.FreightOrderType;
import com.bt.fretchain.primary.pojo.enums.OrderStatus;
import com.bt.fretchain.primary.pojo.enums.PickupType;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

public class AdminFreightOrderDTO {

    @Getter
    @Setter
    public static class ListRequest extends BasePageRequest {

        private Filters filters;

        private DateFilter dateFilter;

        private SortRequest sort;
    }

    @Getter
    @Setter
    public static class Filters {

        private OrderStatus orderStatus;

        /** ACTIVE (placed .. unloading), DELIVERED, CANCELLED, DRAFT, or ALL / empty = every order that was placed (drafts are never mixed in). */
        private String stage;

        private FreightOrderType orderType;

        private String categoryUuid;

        private String subCategoryUuid;

        private String vehicleCategoryUuid;

        private PickupType pickupType;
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

    @Getter
    @Setter
    public static class ListResponse {

        // ---- driver / dispatch
        private String driverName;

        private String driverMobile;

        private String driverVehicle;

        /** A driver has been asked and has not answered yet (waiting until offerExpiresAt). */
        private String offerDriverName;

        private java.time.LocalDateTime offerExpiresAt;

        /** AUTO | MANUAL */
        private String offerMode;

        /** Staff can offer / change the driver now. */
        private Boolean canAssignDriver = false;

        private Integer tripsTotal;
        private Integer tripsDelivered;

        private String orderUuid;

        private String orderNumber;

        private FreightOrderType orderType;

        private OrderStatus orderStatus;

        private PickupType pickupType;

        private LocalDateTime pickupDateTime;

        private String customerName;

        private String customerPhone;

        private String categoryNameEn;

        private String categoryNameFr;

        private String subCategoryNameEn;

        private String subCategoryNameFr;

        private String vehicleCategoryNameEn;

        private String vehicleCategoryNameFr;

        private Double distanceKm;

        private Integer estimatedTimeMinutes;

        private BigDecimal totalAmount;

        private LocalDateTime createdAt;
    }

    @Getter
    @Setter
    public static class DetailResponse {

        // ---- driver / dispatch
        private String driverName;

        private String driverMobile;

        private String driverVehicle;

        /** A driver has been asked and has not answered yet (waiting until offerExpiresAt). */
        private String offerDriverName;

        private java.time.LocalDateTime offerExpiresAt;

        /** AUTO | MANUAL */
        private String offerMode;

        /** Staff can offer / change the driver now. */
        private Boolean canAssignDriver = false;

        /** What the driver recorded at the pickup and at each drop: goods check, photos, signature. */
        private java.util.List<ProofDTO.View> proofs = new java.util.ArrayList<>();

        private String orderUuid;

        private String orderNumber;

        private FreightOrderType orderType;

        private OrderStatus orderStatus;

        private PickupType pickupType;

        private LocalDateTime pickupDateTime;

        private Double distanceKm;

        private Integer estimatedTimeMinutes;

        private String instructionForDriver;

        private BigDecimal totalAmount;

        private CustomerDetail customer;

        private VehicleCategoryDetail vehicleCategory;

        private CategoryDetail category;

        private CategoryDetail subCategory;

        private AddressDetail pickupAddress;

        private List<AddressDetail> dropAddresses;

        private CustomerFreightOrderDTO.ContainerDetailRequest containerDetail;

        private CustomerFreightOrderDTO.BreakBulkDetailRequest breakBulkDetail;

        private CustomerFreightOrderDTO.ParcelDetailRequest parcelDetail;

        private CustomerFreightOrderDTO.BulkMaterialDetailRequest bulkMaterialDetail;

        private CustomerFreightOrderDTO.EstimateResponse pricing;

        /** A multi-trip order: its trips and how far they are. */
        private java.util.List<java.util.Map<String, Object>> trips;
        private Integer tripsTotal;
        private Integer tripsDelivered;
        private Integer tripsCancelled;
        private Integer parallelTrucks;

        /** A trip: the order it belongs to. */
        private String parentOrderUuid;
        private String parentOrderNumber;
        private Integer tripNo;

        /** How the customer paid and what is still to collect, with the coupon. */
        private java.util.Map<String, Object> payment;

        /** Who gets what: commission, the driver's or fleet owner's earning, VAT, insurance (expected until the order is delivered). */
        private java.util.Map<String, Object> settlement;

        private List<CustomerFreightOrderDTO.DocumentRequest> documents;

        private List<StatusLogResponse> statusLogs;
    }

    @Getter
    @Setter
    public static class CustomerDetail {

        private String uuid;

        private String name;

        private String mobile;

        private String email;
    }

    @Getter
    @Setter
    public static class VehicleCategoryDetail {

        private String uuid;

        private String nameEn;

        private String nameFr;

        private String iconUrl;

        private Long maxWeightKg;
    }

    @Getter
    @Setter
    public static class CategoryDetail {

        private String uuid;

        private String nameEn;

        private String nameFr;
    }

    @Getter
    @Setter
    public static class AddressDetail {

        private String addressType;

        private String addressName;

        private String contactName;

        private String contactNumber;

        private String fullAddress;

        private String landmark;

        private Double latitude;

        private Double longitude;

        private Integer sequenceNo;
    }

    @Getter
    @Setter
    public static class StatusLogResponse {

        private OrderStatus orderStatus;

        private String remarks;

        private LocalDateTime statusTime;

        private String updatedByName;
    }
}