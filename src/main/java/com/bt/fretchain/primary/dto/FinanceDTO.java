package com.bt.fretchain.primary.dto;

import com.bt.fretchain.primary.pojo.enums.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class FinanceDTO {

    /** Commission, coupon-cost and wallet rules (Admin > Settings). */
    @Getter
    @Setter
    public static class Settings {
        private BigDecimal shopCommissionPercent;
        private BigDecimal restaurantCommissionPercent;
        private BigDecimal independentDriverCommissionPercent;
        private BigDecimal fleetOwnerCommissionPercent;
        private BigDecimal storeDriverCommissionPercent;
        private BigDecimal freightCommissionPercent;
        private CouponFunding couponFundedBy;
        private BigDecimal couponStoreSharePercent;
        private Boolean vatOnItems;
        /** VAT on every order (shop, food, freight). Stored with the platform pricing. */
        private BigDecimal vatPercent;
        /** key = vehicle category uuid used to price shop / food deliveries (blank = each store's flat fee). */
        private String storeDeliveryCategoryUuid;
        private String storeDeliveryCategoryName;
        private Integer settlementHoldHours;
        private BigDecimal minWithdrawalAmount;
    }

    @Getter
    @Setter
    public static class WalletView {
        private String uuid;
        private WalletOwnerType ownerType;
        private String ownerUuid;
        private String ownerName;
        private BigDecimal availableBalance;
        private BigDecimal pendingBalance;
        private BigDecimal withdrawnBalance;
        private LocalDateTime createdAt;
    }

    @Getter
    @Setter
    public static class TxnView {
        private String txnId;
        private WalletTxnType type;
        private boolean credit;
        private WalletBalanceType balanceType;
        private BigDecimal amount;
        private BigDecimal availableAfter;
        private BigDecimal pendingAfter;
        private String category;
        private String orderType;
        private String orderUuid;
        private String orderNumber;
        private String description;
        private LocalDateTime releaseAt;
        private Boolean released;
        private String actor;
        private LocalDateTime createdAt;
    }

    @Getter
    @Setter
    public static class WalletListRequest extends BasePageRequest {
        private WalletOwnerType ownerType;
    }

    @Getter
    @Setter
    public static class TxnListRequest extends BasePageRequest {
        private WalletTxnType type;
        private String category;
        private String orderNumber;
    }

    // ---------------------------------------------------------------- withdrawals

    @Getter
    @Setter
    public static class WithdrawalCreate {
        private BigDecimal amount;
        private WithdrawalMethod method;
        private String provider;
        private String accountName;
        private String accountNumber;
        private String note;
    }

    @Getter
    @Setter
    public static class WithdrawalView {
        private String uuid;
        private String requestNumber;
        private WalletOwnerType ownerType;
        private String ownerName;
        private String walletUuid;
        private BigDecimal amount;
        private WithdrawalMethod method;
        private String provider;
        private String accountName;
        private String accountNumber;
        private WithdrawalStatus status;
        private String requestedNote;
        private String adminNote;
        private String paymentReference;
        private String reviewedBy;
        private LocalDateTime reviewedAt;
        private LocalDateTime paidAt;
        private LocalDateTime createdAt;
    }

    @Getter
    @Setter
    public static class WithdrawalListRequest extends BasePageRequest {
        private WithdrawalStatus status;
        private WalletOwnerType ownerType;
    }

    @Getter
    @Setter
    public static class WithdrawalDecision {
        /** reason when rejecting, optional note when approving */
        private String note;
        /** mobile money / bank reference, when marking as paid */
        private String paymentReference;
    }

    @Getter
    @Setter
    public static class Adjustment {
        private boolean credit;
        private BigDecimal amount;
        /** CASH_SETTLEMENT (cash handed over by a driver) or ADJUSTMENT */
        private WalletTxnType type;
        private String note;
    }

    // ---------------------------------------------------------------- reports

    @Getter
    @Setter
    public static class Report {
        /** Fretchain's commissions by bucket (item sales: shop / restaurant; delivery: independent / fleet / store fleet; freight). */
        private Map<String, BigDecimal> commissions = new LinkedHashMap<>();
        private BigDecimal totalCommission = BigDecimal.ZERO;
        private BigDecimal couponCostBorne = BigDecimal.ZERO;
        private BigDecimal netPlatformIncome = BigDecimal.ZERO;
        private BigDecimal vatCollected = BigDecimal.ZERO;
        private Map<String, BigDecimal> availableByOwnerType = new LinkedHashMap<>();
        private Map<String, BigDecimal> pendingByOwnerType = new LinkedHashMap<>();
        private BigDecimal pendingWithdrawalsAmount = BigDecimal.ZERO;
        private long pendingWithdrawalsCount;
        private BigDecimal completedWithdrawalsAmount = BigDecimal.ZERO;
        private long completedWithdrawalsCount;
        private List<Map<String, Object>> recentSettlements = new ArrayList<>();
    }

    // ---------------------------------------------------------------- customer top-ups

    @Getter
    @Setter
    public static class TopupRequest {
        private BigDecimal amount;
        /** the Orange Money number that pays (with or without +237) */
        private String msisdn;
    }

    @Getter
    @Setter
    public static class PaymentView {
        private String reference;
        private com.bt.fretchain.primary.pojo.enums.PaymentStatus status;
        private BigDecimal amount;
        /** masked, e.g. 69****123 */
        private String msisdn;
        private String message;
        private LocalDateTime createdAt;
        private LocalDateTime completedAt;
        private LocalDateTime expiresAt;
        /** true when the screen should keep checking */
        private boolean waiting;
    }

    @Getter
    @Setter
    public static class WalletConfig {
        /** false when Orange Money is not set up on this server (top-up is hidden) */
        private boolean topupAvailable;
        private BigDecimal minTopup;
        private BigDecimal maxTopup;
    }

    @Getter
    @Setter
    public static class PaymentListRequest extends BasePageRequest {
        private com.bt.fretchain.primary.pojo.enums.PaymentStatus status;
    }

    /** A payment attempt as the admin sees it (full number, customer, provider status). */
    @Getter
    @Setter
    public static class AdminPaymentView {
        private String reference;
        private String provider;
        private String customerName;
        private String customerMobile;
        private String msisdn;
        private BigDecimal amount;
        private com.bt.fretchain.primary.pojo.enums.PaymentStatus status;
        private String providerStatus;
        private String payToken;
        private String message;
        private boolean credited;
        private LocalDateTime createdAt;
        private LocalDateTime completedAt;
    }

    /** Freight rates (Admin > Finance > Freight pricing). An empty rate = not charged. */
    @Getter
    @Setter
    public static class FreightRates {
        /** Insurance premium as a percentage of the declared cargo value. */
        private BigDecimal insurancePercentage;
        private BigDecimal insuranceMinCharge;
        private BigDecimal helperFee;
        private BigDecimal loadingUnloadingFee;
        private BigDecimal labourPerWorkerFee;
        private BigDecimal labourHourlyRate;
        private BigDecimal forkliftFee;
        private com.bt.fretchain.primary.pojo.enums.ChargeUnit forkliftUnit;
        private BigDecimal craneFee;
        private com.bt.fretchain.primary.pojo.enums.ChargeUnit craneUnit;
        private BigDecimal trolleyFee;
        private com.bt.fretchain.primary.pojo.enums.ChargeUnit trolleyUnit;
        private Integer pickupFreeMinutes;
        private BigDecimal pickupWaitingPerMinute;
        private Integer deliveryFreeMinutes;
        private BigDecimal deliveryWaitingPerMinute;
        private Integer waitingMaxMinutes;
        private BigDecimal dangerousGoodsSurcharge;
        private BigDecimal temperatureSurcharge;
        private BigDecimal nightSurchargePercent;
        private Integer nightStartHour;
        private Integer nightEndHour;
        private BigDecimal emergencySurchargePercent;
        private Integer cancelFreeMinutes;
        private Integer cancelFreeScheduledHours;
        private BigDecimal cancelFeeAssigned;
        private BigDecimal cancelFeeOnTheWay;
        private BigDecimal cancelFeeAtPickupPercent;
    }
}
