package com.bt.fretchain.primary.repository;

import com.bt.fretchain.primary.pojo.WithdrawalRequest;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.Optional;

public interface WithdrawalRequestRepository extends JpaRepository<WithdrawalRequest, Long>, JpaSpecificationExecutor<WithdrawalRequest> {

    Optional<WithdrawalRequest> findByUuid(String uuid);

    boolean existsByRequestNumber(String requestNumber);
}
