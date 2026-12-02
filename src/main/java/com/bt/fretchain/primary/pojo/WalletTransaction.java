package com.bt.fretchain.primary.pojo;

import com.bt.fretchain.primary.pojo.enums.WalletBalanceType;
import com.bt.fretchain.primary.pojo.enums.WalletTxnType;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** One movement of money. Every row has its own transaction id; rows are never edited or deleted. */
@Entity
@Table(name = "wallet_transactions", indexes = {
        @Index(name = "idx_wtx_wallet", columnList = "wallet_id"),
        @Index(name = "idx_wtx_order", columnList = "order_uuid"),
        @Index(name = "idx_wtx_category", columnList = "category")},
        uniqueConstraints = {
                @UniqueConstraint(name = "uk_wtx_txn_id", columnNames = "txn_id"),
                @UniqueConstraint(name = "uk_wtx_idem", columnNames = "idempotency_key")})
@Getter
@Setter
public class WalletTransaction extends BaseEntity {

    /** Unique, human-readable id for accounting, e.g. TX20261202-7K3QX9AB. */
    @Column(name = "txn_id", nullable = false, length = 30)
    private String txnId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "wallet_id", nullable = false)
    private Wallet wallet;

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false, length = 25)
    private WalletTxnType type;

    /** true = money in, false = money out of the balance named in balanceType. */
    @Column(name = "credit", nullable = false)
    private boolean credit;

    @Enumerated(EnumType.STRING)
    @Column(name = "balance_type", nullable = false, length = 12)
    private WalletBalanceType balanceType;

    @Column(name = "amount", nullable = false, precision = 14, scale = 2)
    private BigDecimal amount;

    @Column(name = "available_after", precision = 14, scale = 2)
    private BigDecimal availableAfter;

    @Column(name = "pending_after", precision = 14, scale = 2)
    private BigDecimal pendingAfter;

    /** Reporting bucket, e.g. ITEM_COMMISSION_SHOP, DELIVERY_COMMISSION_FLEET_OWNER, VAT. */
    @Column(name = "category", length = 50)
    private String category;

    @Column(name = "order_type", length = 15)
    private String orderType;

    @Column(name = "order_uuid", length = 64)
    private String orderUuid;

    @Column(name = "order_number", length = 40)
    private String orderNumber;

    @Column(name = "description", length = 300)
    private String description;

    /** Prevents the same business event from being booked twice (e.g. "settle:STORE:<order>:store"). */
    @Column(name = "idempotency_key", length = 150)
    private String idempotencyKey;

    /** For earnings kept in Pending: when they become Available, and whether that has happened. */
    @Column(name = "release_at")
    private LocalDateTime releaseAt;

    @Column(name = "released")
    private Boolean released;

    @Column(name = "withdrawal_id")
    private Long withdrawalId;

    @Column(name = "actor", length = 150)
    private String actor;
}
