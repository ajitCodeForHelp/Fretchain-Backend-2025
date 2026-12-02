package com.bt.fretchain.primary.repository;

import com.bt.fretchain.primary.pojo.PaymentTransaction;
import com.bt.fretchain.primary.pojo.enums.PaymentStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface PaymentTransactionRepository extends JpaRepository<PaymentTransaction, Long>, JpaSpecificationExecutor<PaymentTransaction> {

    Optional<PaymentTransaction> findByReference(String reference);

    Optional<PaymentTransaction> findByPayToken(String payToken);

    boolean existsByReference(String reference);

    long countByCustomer_RecordIdAndStatusIn(Long customerId, Collection<PaymentStatus> statuses);

    long countByCustomer_RecordIdAndCreatedAtAfter(Long customerId, LocalDateTime since);

    List<PaymentTransaction> findTop50ByStatusInAndCreatedAtAfterOrderByCreatedAtAsc(Collection<PaymentStatus> statuses, LocalDateTime since);

    List<PaymentTransaction> findTop20ByCustomer_RecordIdOrderByCreatedAtDesc(Long customerId);
}
