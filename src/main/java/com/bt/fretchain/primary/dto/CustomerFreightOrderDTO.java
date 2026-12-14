package com.bt.fretchain.primary.dto;

import com.bt.fretchain.primary.pojo.enums.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

public class CustomerFreightOrderDTO {

    @Getter
    @Setter
    public static class EstimateRequest {

        @NotBlank
        private String vehicleCategoryUuid;

        @NotNull
        private FreightOrderType orderType;

        @NotNull
        private Double distanceKm;

        @NotNull
        private Integer estimatedTimeMinutes;

        private Integer dropCount = 1;

        private BigDecimal cargoValue;

        private Boolean insurance = false;

        private Boolean manualLaborRequired = false;

        private Boolean forkliftNeeded = false;

        private Boolean craneNeeded = false;

        private Boolean trolleyNeeded = false;

        /** Hours of use of each machine charged per hour (empty = 1 hour minimum). */
        private Double forkliftHours;
        private Double craneHours;
        private Double trolleyHours;

        /** An empty container carries no cargo: no cargo extras (insurance, helpers, workers). */
        private Boolean containerEmpty = false;

        private Boolean dangerousGoods = false;

        private Boolean temperatureSensitive = false;

        /** Cargo category (insurance can be compulsory for it) and the pickup time (night transport). */
        private String categoryUuid;

        private LocalDateTime pickupDateTime;

        /** Mineral / bulk orders without truck lines: trucks x trips per truck. */
        private Integer numberOfTrucks;

        private Integer tripsPerTruck;

        /** Helpers, workers, hours, emergency, truck lines. */
        private PricingOptions options;
    }

    /** What the customer chose that changes the price (all optional). */
    @Getter
    @Setter
    public static class PricingOptions {

        /** Insure the cargo (compulsory for some cargo categories). Needs the declared cargo value. */
        private Boolean insurance;

        private BigDecimal cargoValue;

        private Integer helpers;

        private Boolean loadingUnloading;

        /** Manual labour: number of workers. */
        private Integer workers;

        /** Extended handling time in hours (per worker). */
        private Double handlingHours;

        /** Hours of forklift / crane / trolley, where those are charged per hour. */
        private Double equipmentHours;

        private Boolean emergency;

        /** Mineral / bulk with several trips: helpers, workers, loading help and extra handling are needed on this many trips (the first ones). Empty = every trip. */
        private Integer laborTrips;

        /** Mineral / bulk: each truck with its own vehicle category and its own number of trips. */
        private List<TruckLine> trucks;
    }

    @Getter
    @Setter
    public static class TruckLine {

        private String vehicleCategoryUuid;

        private Integer trips;
    }

    /** One line of the price, as the customer sees it. */
    @Getter
    @Setter
    public static class ChargeLine {

        private String code;
        private String label;
        private BigDecimal quantity;
        private BigDecimal unitPrice;
        private BigDecimal amount;
        private boolean taxable;
        /** true for charges added after the order was placed (waiting time) */
        private boolean actual;
    }

    /** The waiting-time rules, shown before the customer confirms so there is no surprise. */
    @Getter
    @Setter
    public static class WaitingInfo {

        private Integer pickupFreeMinutes;
        private BigDecimal pickupPerMinute;
        private Integer deliveryFreeMinutes;
        private BigDecimal deliveryPerMinute;
        private Integer maxMinutes;
    }

    @Getter
    @Setter
    public static class EstimateResponse {

        /** The itemized price: transport, extras, insurance... (the totals below are their sum plus VAT). */
        private List<ChargeLine> lines = new ArrayList<>();

        private BigDecimal vatPercent;

        private boolean insuranceRequired;

        /** The extras this kind of order can have (HELPERS, LOADING_UNLOADING, WORKERS, EMERGENCY, INSURANCE): the app shows only these. */
        private List<String> allowedExtras = new ArrayList<>();

        private WaitingInfo waiting;

        private BigDecimal baseCharges;

        private BigDecimal baseFare;

        private BigDecimal extraKmFare;

        private BigDecimal multiDropCharges;

        private BigDecimal insuranceCharges;

        private BigDecimal helperCharges;

        private BigDecimal handlingCharges;

        private BigDecimal adminServiceCharge;

        private BigDecimal taxAmount;

        private BigDecimal subTotal;

        private BigDecimal totalAmount;

        /** The coupon applied and the amount it takes off (a negative COUPON line is in the lines). */
        private String couponCode;

        private BigDecimal discountAmount;
    }

    @Getter
    @Setter
    public static class PlaceRequest {
        private boolean useWallet;
    }


    @Getter
    @Setter
    public static class CreateDraftRequest {

        @NotNull
        private FreightOrderType orderType;

        @NotBlank
        private String vehicleCategoryUuid;

        @NotBlank
        private String categoryUuid;

        private String subCategoryUuid;

        @NotNull
        private Double distanceKm;

        @NotNull
        private Integer estimatedTimeMinutes;

        @Valid
        @NotNull
        private AddressRequest pickupAddress;

        @Valid
        @NotNull
        private List<AddressRequest> dropAddresses;
    }


    @Getter
    @Setter
    public static class UpdateDraftRequest {

        private String vehicleCategoryUuid;

        private String categoryUuid;

        private String subCategoryUuid;

        private PickupType pickupType;

        private LocalDateTime pickupDateTime;

        /** Coupon to apply (blank = remove the coupon, missing = leave it as it is). */
        private String couponCode;

        private Double distanceKm;

        private Integer estimatedTimeMinutes;

        private String instructionForDriver;

        private AddressRequest pickupAddress;

        private List<AddressRequest> dropAddresses;

        private ContainerDetailRequest containerDetail;

        private BreakBulkDetailRequest breakBulkDetail;

        private ParcelDetailRequest parcelDetail;

        private BulkMaterialDetailRequest bulkMaterialDetail;

        private List<DocumentRequest> documents;

        /** Helpers, workers, hours, emergency, truck lines, insurance: everything the customer picks that changes the price. */
        private PricingOptions pricingOptions;
    }

    @Getter
    @Setter
    public static class AddressRequest {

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
    public static class ContainerDetailRequest {

        private ContainerLoadType loadType;

        private Boolean dangerousGoods = false;

        private String natureOfGoods;

        private String shippingLine;

        private String shippingLineEmail;

        private Double cargoWeightKg;

        private Boolean insurance = false;

        private BigDecimal cargoValue;

        private Boolean returnEmptyContainer = false;

        private List<ContainerItemRequest> containerItems;
    }

    @Getter
    @Setter
    public static class ContainerItemRequest {

        private String containerNumber;

        private String sealNumber;
    }

    @Getter
    @Setter
    public static class BreakBulkDetailRequest {

        private String cargoType;

        private String otherCargoType;

        private String cargoDetails;

        private String natureOfGoods;

        private Double totalWeightKg;

        private Double totalVolumeCbm;

        private Integer numberOfPieces;

        private String dimensionsPerPiece;

        private Boolean fragile = false;

        private Boolean handlingRequired = false;

        private Boolean safetyRequired = false;

        private Boolean hazardousMaterial = false;

        private Boolean temperatureSensitive = false;

        private Boolean insuranceRequired = false;

        /** Declared value of the cargo (needed when insurance is chosen). */
        private BigDecimal cargoValue;

        /** Hours of use of each machine charged per hour. */
        private Double forkliftHours;
        private Double craneHours;
        private Double trolleyHours;

        private Boolean forkliftNeeded = false;

        private Boolean craneNeeded = false;

        private Boolean trolleyNeeded = false;

        private Boolean manualLaborRequired = false;
    }

    @Getter
    @Setter
    public static class DocumentRequest {

        private FreightOrderDocumentType documentType;

        private String fileUrl;
    }

    @Getter
    @Setter
    public static class SaveDraftResponse {

        private String orderUuid;

        private String orderNumber;

        private BigDecimal totalAmount;
    }


    @Getter
    @Setter
    public static class OrderDetailResponse {

        private String orderUuid;
        private String orderNumber;

        private FreightOrderType orderType;
        private OrderStatus orderStatus;

        private String couponCode;
        private BigDecimal discountAmount;
        private com.bt.fretchain.primary.pojo.enums.StorePaymentMethod paymentMethod;
        private BigDecimal walletPaid;
        private BigDecimal payOnDelivery;

        /** The extras the customer picked (helpers, insurance, hours...), so the screen can show and change them. */
        private PricingOptions pricingOptions;

        private PickupType pickupType;
        private LocalDateTime pickupDateTime;

        private Double distanceKm;
        private Integer estimatedTimeMinutes;

        private String instructionForDriver;

        private VehicleDetail vehicle;

        private CategoryDetail category;

        private CategoryDetail subCategory;

        private AddressRequest pickupAddress;
        private List<AddressRequest> dropAddresses;

        private ContainerDetailRequest containerDetail;
        private BreakBulkDetailRequest breakBulkDetail;

        private BulkMaterialDetailRequest bulkMaterialDetail;

        private ParcelDetailRequest parcelDetail;

        private List<DocumentRequest> documents;

        private EstimateResponse pricing;
    }

    @Getter
    @Setter
    public static class VehicleDetail {

        private String uuid;
        private String nameEn;
        private String nameFr;
        private String iconUrl;
        private Long maxWeightKg;
    }

    @Getter
    @Setter
    public static class PlaceOrderResponse {

        private String orderUuid;
        private String orderNumber;
        private OrderStatus orderStatus;
        private BigDecimal totalAmount;
        private BigDecimal walletPaid;
        private BigDecimal payOnDelivery;
    }


    @Getter
    @Setter
    public static class ParcelDetailRequest {

        private String packageType;

        private Integer numberOfPackages;

        private Double weightKg;

        private Boolean fragile = false;

        private BigDecimal codAmount;

        private BigDecimal packageValue;

        private String packagingType;

        /** SMALL, MEDIUM or LARGE. */
        private String parcelSize;

        private Boolean expressDelivery = false;

        private Boolean sameDay = false;

        private LocalDateTime scheduledDeliveryTime;
    }

    @Getter
    @Setter
    public static class BulkMaterialDetailRequest {

        private String materialType;

        private String otherMaterialType;

        private String quantityUnit; // TONS, CUBIC_METERS

        private Double quantity;

        private Double estimatedWeightKg;

        private String loadingSite;

        private String siteAccessibility; // GOOD_ROAD, OFF_ROAD, MUDDY, MOUNTAIN

        private String deliverySite;

        private String deliveryTimeWindow;

        private String deliveryInstructions;

        private Integer numberOfTrucksNeeded;

        private Integer estimatedNumberOfTrips;

        /** Road access to the delivery site (the loading site uses siteAccessibility). */
        private String deliverySiteAccessibility;

        /** LOADER (a loader at the site) or BY_HAND. */
        private String loadingMethod;

        /** TIPPED, BY_HAND or CRANE. */
        private String unloadingMethod;
    }


    @Getter
    @Setter
    public static class CategoryDetail {

        private String uuid;

        private String nameEn;

        private String nameFr;
    }
}

