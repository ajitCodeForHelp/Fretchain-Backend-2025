package com.bt.fretchain.primary.repository;

import com.bt.fretchain.primary.pojo.OrderFinancial;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface OrderFinancialRepository extends JpaRepository<OrderFinancial, Long> {

    Optional<OrderFinancial> findByOrderTypeAndOrderUuid(String orderType, String orderUuid);
}
