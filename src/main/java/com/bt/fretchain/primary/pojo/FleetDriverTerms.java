package com.bt.fretchain.primary.pojo;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * What a fleet owner agreed with one of his drivers. A record for the owner and the driver only: Fretchain pays the owner
 * and never uses this to move money. PERCENT = share of the owner's earning per trip, PER_TRIP = fixed amount per trip,
 * SALARY = a monthly amount the owner adds as "due" by hand, MANUAL = no rule.
 */
@Entity
@Table(name = "fleet_driver_terms", uniqueConstraints = @UniqueConstraint(name = "uk_fdt_driver", columnNames = "driver_id"))
@Getter
@Setter
public class FleetDriverTerms extends BaseEntity {

    public enum Model { PERCENT, PER_TRIP, SALARY, MANUAL }

    @Column(name = "driver_id", nullable = false)
    private Long driverId;

    @Column(name = "vendor_id", nullable = false)
    private Long vendorId;

    @Enumerated(EnumType.STRING)
    @Column(name = "model", nullable = false, length = 12)
    private Model model = Model.MANUAL;

    @Column(name = "model_value", precision = 14, scale = 2)
    private BigDecimal value;

    /** Trips delivered before this day are not counted, so old trips do not appear as a sudden balance. */
    @Column(name = "start_date")
    private LocalDate startDate;
}
