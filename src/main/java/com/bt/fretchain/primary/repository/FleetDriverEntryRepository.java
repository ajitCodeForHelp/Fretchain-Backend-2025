package com.bt.fretchain.primary.repository;

import com.bt.fretchain.primary.pojo.FleetDriverEntry;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

public interface FleetDriverEntryRepository extends JpaRepository<FleetDriverEntry, Long> {
    List<FleetDriverEntry> findTop200ByDriverIdAndVendorIdAndDeletedFalseOrderByEntryDateDescRecordIdDesc(Long driverId, Long vendorId);
    List<FleetDriverEntry> findByVendorIdAndDeletedFalse(Long vendorId);
    Optional<FleetDriverEntry> findByUuidAndDeletedFalse(String uuid);
    boolean existsByIdemKey(String idemKey);

    @Query("select e.type, coalesce(sum(e.amount), 0) from FleetDriverEntry e where e.driverId = ?1 and e.vendorId = ?2 and e.deleted = false group by e.type")
    List<Object[]> totals(Long driverId, Long vendorId);
}
