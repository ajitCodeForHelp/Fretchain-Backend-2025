package com.bt.fretchain.primary.repository;

import com.bt.fretchain.primary.pojo.WalletTransaction;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.time.LocalDateTime;
import java.util.List;

public interface WalletTransactionRepository extends JpaRepository<WalletTransaction, Long>, JpaSpecificationExecutor<WalletTransaction> {

    boolean existsByIdempotencyKey(String idempotencyKey);

    boolean existsByTxnId(String txnId);

    List<WalletTransaction> findByCreditTrueAndBalanceTypeAndReleasedFalseAndReleaseAtBefore(
            com.bt.fretchain.primary.pojo.enums.WalletBalanceType balanceType, LocalDateTime now);
}
