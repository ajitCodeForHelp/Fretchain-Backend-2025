package com.bt.fretchain.primary.repository;

import com.bt.fretchain.primary.pojo.FleetDriverTerms;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface FleetDriverTermsRepository extends JpaRepository<FleetDriverTerms, Long> {
    Optional<FleetDriverTerms> findByDriverIdAndDeletedFalse(Long driverId);
    List<FleetDriverTerms> findByVendorIdAndDeletedFalse(Long vendorId);
}
