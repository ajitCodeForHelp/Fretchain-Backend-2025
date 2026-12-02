package com.bt.fretchain.primary.pojo;

import com.bt.fretchain.primary.pojo.enums.WalletOwnerType;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;

/**
 * One wallet per owner (a customer, a driver, a fleet owner, a shop, a restaurant) plus two of Fretchain's own
 * (PLATFORM income, PLATFORM_TAX VAT). Balances only change through WalletTransaction rows (see WalletService).
 */
@Entity
@Table(name = "wallets", uniqueConstraints = @UniqueConstraint(name = "uk_wallet_owner", columnNames = {"owner_type", "owner_id"}),
        indexes = @Index(name = "idx_wallet_owner_type", columnList = "owner_type"))
@Getter
@Setter
public class Wallet extends BaseEntity {

    @Enumerated(EnumType.STRING)
    @Column(name = "owner_type", nullable = false, length = 20)
    private WalletOwnerType ownerType;

    /** record id of the customer / driver / vendor login / shop / restaurant (0 for the platform wallets). */
    @Column(name = "owner_id", nullable = false)
    private Long ownerId;

    @Column(name = "owner_uuid", length = 64)
    private String ownerUuid;

    @Column(name = "owner_name", length = 200)
    private String ownerName;

    /** Money usable or withdrawable now. A driver holding customers' cash can be negative until he settles. */
    @Column(name = "available_balance", nullable = false, precision = 14, scale = 2)
    private BigDecimal availableBalance = BigDecimal.ZERO;

    /** Money waiting for validation; moves to available at its release time. */
    @Column(name = "pending_balance", nullable = false, precision = 14, scale = 2)
    private BigDecimal pendingBalance = BigDecimal.ZERO;

    /** Money already transferred to the owner (lifetime). */
    @Column(name = "withdrawn_balance", nullable = false, precision = 14, scale = 2)
    private BigDecimal withdrawnBalance = BigDecimal.ZERO;

    @Version
    @Column(name = "version")
    private Long version;
}
