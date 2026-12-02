package com.bt.fretchain.primary.repository;

import com.bt.fretchain.primary.pojo.PaymentMethodSetting;
import com.bt.fretchain.primary.pojo.enums.PaymentMethodType;
import com.bt.fretchain.primary.pojo.enums.PaymentOrderType;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface PaymentMethodSettingRepository extends JpaRepository<PaymentMethodSetting, Long> {

    Optional<PaymentMethodSetting> findByMethodAndOrderType(PaymentMethodType method, PaymentOrderType orderType);
}
