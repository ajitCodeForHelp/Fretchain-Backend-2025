package com.bt.fretchain.primary.repository;

import com.bt.fretchain.primary.pojo.Wallet;
import com.bt.fretchain.primary.pojo.enums.WalletOwnerType;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;

public interface WalletRepository extends JpaRepository<Wallet, Long>, JpaSpecificationExecutor<Wallet> {

    Optional<Wallet> findByOwnerTypeAndOwnerId(WalletOwnerType ownerType, Long ownerId);

    Optional<Wallet> findByUuid(String uuid);

    /** Row lock: two settlements or withdrawals on one wallet never interleave. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select w from Wallet w where w.recordId = :id")
    Optional<Wallet> lockById(Long id);
}
