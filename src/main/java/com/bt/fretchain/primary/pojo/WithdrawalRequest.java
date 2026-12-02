package com.bt.fretchain.primary.pojo;

import com.bt.fretchain.primary.pojo.enums.WithdrawalMethod;
import com.bt.fretchain.primary.pojo.enums.WithdrawalStatus;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** A manual withdrawal: the owner asks, the admin approves or rejects, pays outside the system and records the payment. */
@Entity
@Table(name = "withdrawal_requests", indexes = {
        @Index(name = "idx_wd_wallet", columnList = "wallet_id"),
        @Index(name = "idx_wd_status", columnList = "status")},
        uniqueConstraints = @UniqueConstraint(name = "uk_wd_number", columnNames = "request_number"))
@Getter
@Setter
public class WithdrawalRequest extends BaseEntity {

    @Column(name = "request_number", nullable = false, length = 30)
    private String requestNumber;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "wallet_id", nullable = false)
    private Wallet wallet;

    @Column(name = "amount", nullable = false, precision = 14, scale = 2)
    private BigDecimal amount;

    @Enumerated(EnumType.STRING)
    @Column(name = "method", nullable = false, length = 20)
    private WithdrawalMethod method;

    /** MTN / Orange / bank name. */
    @Column(name = "provider", length = 60)
    private String provider;

    @Column(name = "account_name", length = 150)
    private String accountName;

    /** Mobile money number or bank account. */
    @Column(name = "account_number", length = 80)
    private String accountNumber;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 15)
    private WithdrawalStatus status = WithdrawalStatus.REQUESTED;

    @Column(name = "requested_note", length = 300)
    private String requestedNote;

    /** Admin's reason when rejecting, or note when approving. */
    @Column(name = "admin_note", length = 300)
    private String adminNote;

    /** Mobile money / bank reference of the payment the admin made. */
    @Column(name = "payment_reference", length = 100)
    private String paymentReference;

    @Column(name = "reviewed_by", length = 150)
    private String reviewedBy;

    @Column(name = "reviewed_at")
    private LocalDateTime reviewedAt;

    @Column(name = "paid_at")
    private LocalDateTime paidAt;
}
