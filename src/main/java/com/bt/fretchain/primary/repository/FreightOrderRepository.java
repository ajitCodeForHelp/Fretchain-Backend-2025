package com.bt.fretchain.primary.repository;

import com.bt.fretchain.primary.pojo.FreightOrder;
import com.bt.fretchain.primary.pojo.SystemUser;
import com.bt.fretchain.primary.pojo.enums.OrderStatus;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import jakarta.persistence.LockModeType;

import java.util.List;
import java.util.Optional;

public interface FreightOrderRepository extends JpaRepository<FreightOrder, Long>
        , JpaSpecificationExecutor<FreightOrder> {
    Optional<FreightOrder> findByUuidAndDeletedFalse(String uuid);

    Optional<FreightOrder> findByOrderNumberIgnoreCaseAndDeletedFalse(String orderNumber);

    /** The trips of a multi-trip order, in order. */
    List<FreightOrder> findByParentOrderAndDeletedFalseOrderByTripNoAsc(FreightOrder parent);


    Optional<FreightOrder> findByUuidAndCustomerAndDeletedFalse(
            String orderUuid,
            SystemUser customer
    );

    /** Same lookup, but locks the row so two overlapping saves of one draft run one after the other. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT f FROM FreightOrder f WHERE f.uuid = :orderUuid AND f.customer = :customer AND f.deleted = false")
    Optional<FreightOrder> lockByUuidAndCustomer(
            @org.springframework.data.repository.query.Param("orderUuid") String orderUuid,
            @org.springframework.data.repository.query.Param("customer") SystemUser customer
    );

    /** Scheduled jobs still waiting for a driver whose pickup time is near (offered by the scheduler in AUTO mode). */
    @Query("""
            SELECT f
            FROM FreightOrder f
            WHERE f.deleted = false
            AND f.driver IS NULL
            AND f.pickupType = com.bt.fretchain.primary.pojo.enums.PickupType.SCHEDULED
            AND f.orderStatus IN (com.bt.fretchain.primary.pojo.enums.OrderStatus.PLACED, com.bt.fretchain.primary.pojo.enums.OrderStatus.DRIVER_REQUESTED)
            AND f.pickupDateTime <= :limit
            """)
    List<FreightOrder> findScheduledDue(java.time.LocalDateTime limit);

    @Query("""
            SELECT f
            FROM FreightOrder f
            WHERE f.customer = :customer
            AND f.category.uuid = :categoryUuid
            AND (
                  (:subCategoryUuid IS NULL AND f.subCategory IS NULL)
                  OR f.subCategory.uuid = :subCategoryUuid
            )
            AND f.orderStatus = :orderStatus
            AND f.deleted = false
            ORDER BY f.modifiedAt DESC
            """)
    Optional<FreightOrder> findLatestDraft(
            SystemUser customer,
            String categoryUuid,
            String subCategoryUuid,
            OrderStatus orderStatus
    );


    @Query("""
                SELECT f
                FROM FreightOrder f
                WHERE f.customer = :customer
                  AND f.category.uuid = :categoryUuid
                  AND f.orderStatus = :orderStatus
                  AND f.deleted = false
                ORDER BY f.modifiedAt DESC
            """)
    List<FreightOrder> findLatestDraft(
            SystemUser customer,
            String categoryUuid,
            OrderStatus orderStatus,
            Pageable pageable
    );
}