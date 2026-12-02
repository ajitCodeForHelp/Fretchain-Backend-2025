package com.bt.fretchain.primary.pojo;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;

/**
 * One line of a freight order's price (transport, helpers, equipment, insurance, waiting...). The lines ARE the price: they
 * are shown to the customer before and after the order, and settlement reads them. "Estimate" lines are replaced whenever the
 * draft is priced again; "actual" lines (waiting time) are added when the delivery is done.
 */
@Entity
@Table(name = "freight_order_charges", indexes = @Index(name = "idx_foc_order", columnList = "freight_order_id"))
@Getter
@Setter
public class FreightOrderCharge extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "freight_order_id", nullable = false)
    private FreightOrder freightOrder;

    /** TRANSPORT, MULTI_DROP, TRUCK_TRIPS, INSURANCE, HELPERS, LOADING_UNLOADING, FORKLIFT, CRANE, TROLLEY, LABOUR, EXTENDED_HANDLING,
     *  DANGEROUS_GOODS, TEMPERATURE, NIGHT, EMERGENCY, WAITING_PICKUP, WAITING_DELIVERY */
    @Column(name = "code", nullable = false, length = 30)
    private String code;

    @Column(name = "label", length = 200)
    private String label;

    @Column(name = "quantity", precision = 10, scale = 2)
    private BigDecimal quantity = BigDecimal.ONE;

    @Column(name = "unit_price", precision = 14, scale = 2)
    private BigDecimal unitPrice = BigDecimal.ZERO;

    @Column(name = "amount", nullable = false, precision = 14, scale = 2)
    private BigDecimal amount;

    /** VAT applies (everything except the insurance premium). Also the base of Fretchain's commission. */
    @Column(name = "taxable")
    private Boolean taxable = true;

    /** true for lines added after the order was placed (waiting time). */
    @Column(name = "actual")
    private Boolean actual = false;

    @Column(name = "sort_order")
    private Integer sortOrder = 0;
}
