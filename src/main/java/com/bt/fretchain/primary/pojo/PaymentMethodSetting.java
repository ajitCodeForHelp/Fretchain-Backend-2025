package com.bt.fretchain.primary.pojo;

import com.bt.fretchain.primary.pojo.enums.PaymentMethodType;
import com.bt.fretchain.primary.pojo.enums.PaymentOrderType;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

/** Whether a payment method is offered to customers for one kind of order (set by the admin). */
@Entity
@Table(name = "payment_method_settings", uniqueConstraints = @UniqueConstraint(name = "uk_pms", columnNames = {"method", "order_type"}))
@Getter
@Setter
public class PaymentMethodSetting extends BaseEntity {

    @Enumerated(EnumType.STRING)
    @Column(name = "method", nullable = false, length = 30)
    private PaymentMethodType method;

    @Enumerated(EnumType.STRING)
    @Column(name = "order_type", nullable = false, length = 20)
    private PaymentOrderType orderType;

    @Column(name = "enabled", nullable = false)
    private Boolean enabled = true;
}
