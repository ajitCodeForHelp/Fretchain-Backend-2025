package com.bt.fretchain.primary.serviceImpl;

import com.bt.fretchain.bean.KeyValueDto;
import com.bt.fretchain.exception.BadRequestException;
import com.bt.fretchain.primary.dto.DriverDTO;
import com.bt.fretchain.primary.service.DriverService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Public driver sign-up. A driver either picks a vendor (fleet owner) or picks none,
 * which means the driver works directly for the Fretchain platform (vendor = null).
 * The driver is created unverified: the platform (or nobody else) verifies the documents
 * before the driver can log in to the driver app.
 */
@Service
@RequiredArgsConstructor
public class DriverRegistrationService {

    private final DriverService driverService;
    private final VendorService vendorService;
    private final com.bt.fretchain.primary.service.VehicleService vehicleService;
    private final com.bt.fretchain.primary.repository.VehicleCategoryRepository vehicleCategories;

    /** Approved, active vendors the driver can choose from. */
    @Transactional(readOnly = true)
    public List<KeyValueDto> vendors() {
        return vendorService.keyValue();
    }

    /** Vehicle categories offered on the sign-up form of a platform driver. */
    @Transactional(readOnly = true)
    public List<KeyValueDto> vehicleCategories() {
        return vehicleCategories.findByActiveTrueAndDeletedFalseOrderBySortOrderAsc().stream()
                .map(c -> new KeyValueDto(c.getUuid(), c.getNameEn())).toList();
    }

    @Transactional
    public void register(DriverDTO.SaveOrUpdate req) {
        if (req.getPassword() == null || req.getPassword().length() < 6) {
            throw new BadRequestException("driver.password.required");
        }
        // vendor must be one of the selectable (approved, active) vendors; blank = Fretchain platform driver
        if (req.getVendorUuid() != null && !req.getVendorUuid().isBlank()
                && vendorService.keyValue().stream().noneMatch(v -> v.getKey().equals(req.getVendorUuid()))) {
            throw new BadRequestException("driver.vendor.notapproved");
        }
        // a fleet owner's driver gets a vehicle from the owner later; a platform driver may send his own vehicle now (reviewed by the platform)
        req.setVehicleUuid(null);
        var own = req.getOwnVehicle();
        req.setOwnVehicle(null);
        boolean platformDriver = req.getVendorUuid() == null || req.getVendorUuid().isBlank();
        if (own != null && platformDriver && own.getVehicleNumber() != null && !own.getVehicleNumber().isBlank()) {
            if (own.getVehicleCategoryUuid() == null || own.getVehicleCategoryUuid().isBlank()) throw new BadRequestException("vehicle.category.required");
            req.setVehicleUuid(vehicleService.saveUnverified(own).getUuid());
        }
        driverService.saveUnverified(req, null);
    }
}
