package com.bt.fretchain.primary.pojo;

import com.bt.fretchain.primary.pojo.enums.ChargeUnit;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;

/**
 * Rates of the freight price (one row, edited by the admin). Transport itself comes from the vehicle category
 * (Base Charges, Base Fare, Base KM, Per KM Fare, Multi Drop); the insurance percentage and VAT stay in Settings > Pricing.
 * A rate left empty means "not charged".
 */
@Entity
@Table(name = "freight_pricing_settings")
@Getter
@Setter
public class FreightPricingSetting extends BaseEntity {

    // ---- insurance (percentage of the declared cargo value comes from Settings > Pricing)
    @Column(name = "insurance_min_charge", precision = 12, scale = 2)
    private BigDecimal insuranceMinCharge;

    // ---- helpers and handling
    /** Fixed fee per additional helper. */
    @Column(name = "helper_fee", precision = 12, scale = 2)
    private BigDecimal helperFee;

    /** Loading and unloading assistance: fee per operation (once per order). */
    @Column(name = "loading_unloading_fee", precision = 12, scale = 2)
    private BigDecimal loadingUnloadingFee;

    /** Manual labour: fee per worker. */
    @Column(name = "labour_per_worker_fee", precision = 12, scale = 2)
    private BigDecimal labourPerWorkerFee;

    /** Extended handling time: hourly rate per worker. */
    @Column(name = "labour_hourly_rate", precision = 12, scale = 2)
    private BigDecimal labourHourlyRate;

    // ---- equipment (break bulk)
    @Column(name = "forklift_fee", precision = 12, scale = 2) private BigDecimal forkliftFee;
    @Enumerated(EnumType.STRING) @Column(name = "forklift_unit", length = 20) private ChargeUnit forkliftUnit = ChargeUnit.PER_INTERVENTION;
    @Column(name = "crane_fee", precision = 12, scale = 2) private BigDecimal craneFee;
    @Enumerated(EnumType.STRING) @Column(name = "crane_unit", length = 20) private ChargeUnit craneUnit = ChargeUnit.PER_INTERVENTION;
    @Column(name = "trolley_fee", precision = 12, scale = 2) private BigDecimal trolleyFee;
    @Enumerated(EnumType.STRING) @Column(name = "trolley_unit", length = 20) private ChargeUnit trolleyUnit = ChargeUnit.PER_INTERVENTION;

    // ---- waiting time: counted separately at pickup and at delivery
    @Column(name = "pickup_free_minutes") private Integer pickupFreeMinutes = 30;
    @Column(name = "pickup_waiting_per_minute", precision = 12, scale = 2) private BigDecimal pickupWaitingPerMinute;
    @Column(name = "delivery_free_minutes") private Integer deliveryFreeMinutes = 30;
    @Column(name = "delivery_waiting_per_minute", precision = 12, scale = 2) private BigDecimal deliveryWaitingPerMinute;
    /** Most minutes charged at one location (protects the customer from a runaway charge). */
    @Column(name = "waiting_max_minutes") private Integer waitingMaxMinutes = 240;

    // ---- surcharges
    @Column(name = "dangerous_goods_surcharge", precision = 12, scale = 2) private BigDecimal dangerousGoodsSurcharge;
    @Column(name = "temperature_surcharge", precision = 12, scale = 2) private BigDecimal temperatureSurcharge;
    /** Percentage of the transport charge for a pickup at night / for an emergency order. */
    @Column(name = "night_surcharge_percent", precision = 5, scale = 2) private BigDecimal nightSurchargePercent;
    @Column(name = "night_start_hour") private Integer nightStartHour = 22;
    @Column(name = "night_end_hour") private Integer nightEndHour = 5;
    @Column(name = "emergency_surcharge_percent", precision = 5, scale = 2) private BigDecimal emergencySurchargePercent;

    // ---- cancellation by the customer after a driver has been assigned (empty = the standard value, 0 = no fee)
    /** A customer may cancel free of charge for this many minutes after the driver accepted. */
    @Column(name = "cancel_free_minutes") private Integer cancelFreeMinutes;
    /** A scheduled order whose pickup is more than this many hours away can be cancelled free even with a driver assigned. */
    @Column(name = "cancel_free_scheduled_hours") private Integer cancelFreeScheduledHours;
    /** Flat fee once the driver is assigned (after the free minutes) / once the driver is on the way to the pickup. */
    @Column(name = "cancel_fee_assigned", precision = 12, scale = 2) private BigDecimal cancelFeeAssigned;
    @Column(name = "cancel_fee_on_the_way", precision = 12, scale = 2) private BigDecimal cancelFeeOnTheWay;
    /** Once the driver has arrived at the pickup: this percentage of the order total (never less than the on-the-way fee). */
    @Column(name = "cancel_fee_at_pickup_percent", precision = 5, scale = 2) private BigDecimal cancelFeeAtPickupPercent;
}
