package com.bt.fretchain.primary.pojo;

import com.bt.fretchain.primary.pojo.enums.PaymentStatus;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** One attempt to add money to a customer's wallet through a payment provider (Orange Money). */
@Entity
@Table(name = "payment_transactions", indexes = {
        @Index(name = "idx_pt_customer", columnList = "customer_id"),
        @Index(name = "idx_pt_status", columnList = "status")},
        uniqueConstraints = {
                @UniqueConstraint(name = "uk_pt_reference", columnNames = "reference"),
                @UniqueConstraint(name = "uk_pt_paytoken", columnNames = "pay_token")})
@Getter
@Setter
public class PaymentTransaction extends BaseEntity {

    /** Our own id for the attempt (sent to the provider as orderId). */
    @Column(name = "reference", nullable = false, length = 40)
    private String reference;

    @Column(name = "provider", nullable = false, length = 20)
    private String provider = "ORANGE_MONEY";

    @Column(name = "purpose", nullable = false, length = 20)
    private String purpose = "WALLET_TOPUP";

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "customer_id", nullable = false)
    private SystemUser customer;

    /** The number that pays, without country code (e.g. 69xxxxxxx). */
    @Column(name = "msisdn", nullable = false, length = 20)
    private String msisdn;

    @Column(name = "amount", nullable = false, precision = 14, scale = 2)
    private BigDecimal amount;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 15)
    private PaymentStatus status = PaymentStatus.CREATED;

    /** Orange's payToken (MPxxxx): how the payment is looked up later. */
    @Column(name = "pay_token", length = 60)
    private String payToken;

    /** The provider's last status word, as received. */
    @Column(name = "provider_status", length = 30)
    private String providerStatus;

    /** A short, customer-safe explanation of a failure. */
    @Column(name = "message", length = 300)
    private String message;

    @Column(name = "expires_at")
    private LocalDateTime expiresAt;

    @Column(name = "completed_at")
    private LocalDateTime completedAt;

    /** True once the wallet was credited (it happens at most once). */
    @Column(name = "credited")
    private Boolean credited = false;
}
