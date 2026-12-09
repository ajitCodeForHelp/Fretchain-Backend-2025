package com.bt.fretchain.primary.repository;

import com.bt.fretchain.primary.dto.AvailableDriverResponse;
import com.bt.fretchain.primary.pojo.Driver;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.List;
import java.util.Optional;

public interface DriverRepository extends
        JpaRepository<Driver, Long>,
        JpaSpecificationExecutor<Driver> ,
        DriverRepositoryCustom {

    Optional<Driver> findByUuidAndDeletedFalse(String uuid);

    Optional<Driver> findByMobileAndDeletedFalse(String mobile);

    Optional<Driver> findByUsernameAndDeletedFalse(String username);

    List<Driver> findByActiveTrueAndDeletedFalseOrderByFullNameAsc();

    List<Driver> findByVendor_UuidAndActiveTrueAndDeletedFalseOrderByFullNameAsc(String vendorUuid);

    Optional<Driver> findFirstByVehicle_RecordIdAndDeletedFalse(Long vehicleId);

    long countByVendor_UuidAndDeletedFalse(String vendorUuid);

    /** Vehicles that already belong to a driver. */
    @org.springframework.data.jpa.repository.Query("select d.vehicle.recordId from Driver d where d.vehicle is not null and d.deleted = false")
    java.util.List<Long> assignedVehicleIds();
    List<AvailableDriverResponse> getAvailableDriversForOrder(
            Long orderId
    );
}