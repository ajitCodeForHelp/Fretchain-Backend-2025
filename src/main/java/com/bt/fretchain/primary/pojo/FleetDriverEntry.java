package com.bt.fretchain.primary.pojo;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** One line of a fleet driver's record with his owner. Amounts are positive; the type says which way they count. */
@Entity
@Table(name = "fleet_driver_entries", indexes = {@Index(name = "idx_fde_driver", columnList = "driver_id"), @Index(name = "idx_fde_vendor", columnList = "vendor_id")},
        uniqueConstraints = @UniqueConstraint(name = "uk_fde_key", columnNames = "idem_key"))
@Getter
@Setter
public class FleetDriverEntry extends BaseEntity {

    /** EARNING and CASH_HANDOVER raise what the owner owes the driver; PAYOUT and CASH_COLLECTED lower it. */
    public enum Type { EARNING, PAYOUT, CASH_COLLECTED, CASH_HANDOVER }

    /** For payouts: what the driver said about it. */
    public enum Status { RECORDED, CONFIRMED, DISPUTED }

    @Column(name = "driver_id", nullable = false)
    private Long driverId;

    @Column(name = "vendor_id", nullable = false)
    private Long vendorId;

    @Enumerated(EnumType.STRING)
    @Column(name = "entry_type", nullable = false, length = 16)
    private Type type;

    @Column(name = "amount", nullable = false, precision = 14, scale = 2)
    private BigDecimal amount;

    @Column(name = "entry_date", nullable = false)
    private LocalDate entryDate;

    @Column(name = "method", length = 30)
    private String method;

    @Column(name = "note", length = 500)
    private String note;

    @Column(name = "order_type", length = 15)
    private String orderType;

    @Column(name = "order_uuid", length = 64)
    private String orderUuid;

    @Column(name = "order_number", length = 40)
    private String orderNumber;

    /** true when the system made it from a delivered trip; false when the owner typed it. */
    @Column(name = "auto_entry", nullable = false)
    private boolean auto;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", length = 12)
    private Status status;

    @Column(name = "confirmed_at")
    private LocalDateTime confirmedAt;

    @Column(name = "dispute_note", length = 500)
    private String disputeNote;

    @Column(name = "idem_key", length = 120)
    private String idemKey;
}
