package com.bt.fretchain.primary.serviceImpl;

import com.bt.fretchain.bean.KeyValueDto;
import com.bt.fretchain.exception.BadRequestException;
import com.bt.fretchain.exception.ResourceNotFoundException;
import com.bt.fretchain.primary.dto.DriverDTO;
import com.bt.fretchain.primary.dto.VehicleDTO;
import com.bt.fretchain.primary.pojo.RestaurantMaster;
import com.bt.fretchain.primary.pojo.ShopMaster;
import com.bt.fretchain.primary.pojo.SystemUser;
import com.bt.fretchain.primary.pojo.enums.UserTypeEnum;
import com.bt.fretchain.primary.repository.RestaurantMasterRepository;
import com.bt.fretchain.primary.repository.ShopMasterRepository;
import com.bt.fretchain.primary.repository.SystemUserRepository;
import com.bt.fretchain.bean.DataTableResponsePacket;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * A shop or restaurant can have its own delivery fleet: a fleet owner (vendor) linked to it.
 * <ul>
 *   <li>The platform admin links / unlinks the vendor ({@link #linkShop}, {@link #linkRestaurant}).</li>
 *   <li>The store's staff manage the drivers and vehicles of that vendor through the same rules the vendor panel
 *       uses (it simply delegates to {@link VendorFleetService}); the platform still verifies them.</li>
 *   <li>Dispatch offers the store's own drivers its orders first, and keeps them off everyone else's work.</li>
 * </ul>
 */
@Service
@RequiredArgsConstructor
public class StoreFleetService {

    private final VendorFleetService fleet;
    private final SystemUserRepository users;
    private final ShopMasterRepository shops;
    private final RestaurantMasterRepository restaurants;

    // ---------------------------------------------------------------- admin: link a vendor to a store

    /** The linked vendor as key = vendor login uuid, value = login name; null when the store has no fleet. */
    @Transactional(readOnly = true)
    public KeyValueDto shopLink(String shopUuid) {
        return toKv(shop(shopUuid).getFleetVendor());
    }

    @Transactional(readOnly = true)
    public KeyValueDto restaurantLink(String restaurantUuid) {
        return toKv(restaurant(restaurantUuid).getFleetVendor());
    }

    /** vendorUuid blank = remove the link. */
    @Transactional
    public KeyValueDto linkShop(String shopUuid, String vendorUuid, SystemUser actor) {
        ShopMaster s = shop(shopUuid);
        s.setFleetVendor(vendor(vendorUuid));
        s.setModifiedBy(actor.getRecordId());
        return toKv(shops.save(s).getFleetVendor());
    }

    @Transactional
    public KeyValueDto linkRestaurant(String restaurantUuid, String vendorUuid, SystemUser actor) {
        RestaurantMaster r = restaurant(restaurantUuid);
        r.setFleetVendor(vendor(vendorUuid));
        r.setModifiedBy(actor.getRecordId());
        return toKv(restaurants.save(r).getFleetVendor());
    }

    // ---------------------------------------------------------------- the store's staff: manage the linked vendor's fleet

    /** The vendor login of a shop's fleet, or "no fleet" (400). */
    @Transactional(readOnly = true)
    public SystemUser vendorOf(ShopMaster shop) {
        return required(shop.getFleetVendor());
    }

    @Transactional(readOnly = true)
    public SystemUser vendorOf(RestaurantMaster restaurant) {
        return required(restaurant.getFleetVendor());
    }

    public boolean hasFleet(ShopMaster shop) {
        return shop.getFleetVendor() != null;
    }

    public boolean hasFleet(RestaurantMaster restaurant) {
        return restaurant.getFleetVendor() != null;
    }

    @Transactional(readOnly = true)
    public DataTableResponsePacket<VehicleDTO.Detail> vehicles(SystemUser vendor, VehicleDTO.ListOrSearchData req) {
        return fleet.vehicles(vendor, req);
    }

    @Transactional(readOnly = true)
    public VehicleDTO.Detail vehicle(SystemUser vendor, String uuid) {
        return fleet.vehicle(vendor, uuid);
    }

    @Transactional
    public VehicleDTO.Detail saveVehicle(SystemUser vendor, VehicleDTO.SaveOrUpdate req) {
        return fleet.saveVehicle(vendor, req);
    }

    @Transactional
    public VehicleDTO.Detail updateVehicle(SystemUser vendor, String uuid, VehicleDTO.SaveOrUpdate req) {
        return fleet.updateVehicle(vendor, uuid, req);
    }

    @Transactional
    public void vehicleStatus(SystemUser vendor, String uuid, boolean active) {
        fleet.vehicleStatus(vendor, uuid, active);
    }

    @Transactional(readOnly = true)
    public List<KeyValueDto> vehicleCategories(SystemUser vendor, String lang) {
        return fleet.vehicleCategories(vendor, lang);
    }

    @Transactional(readOnly = true)
    public DataTableResponsePacket<DriverDTO.Detail> drivers(SystemUser vendor, DriverDTO.ListOrSearchData req) {
        return fleet.drivers(vendor, req);
    }

    @Transactional(readOnly = true)
    public DriverDTO.Detail driver(SystemUser vendor, String uuid) {
        return fleet.driver(vendor, uuid);
    }

    @Transactional
    public DriverDTO.Detail saveDriver(SystemUser vendor, DriverDTO.SaveOrUpdate req) {
        return fleet.saveDriver(vendor, req);
    }

    @Transactional
    public DriverDTO.Detail updateDriver(SystemUser vendor, String uuid, DriverDTO.SaveOrUpdate req) {
        return fleet.updateDriver(vendor, uuid, req);
    }

    @Transactional
    public void driverStatus(SystemUser vendor, String uuid, boolean active) {
        fleet.driverStatus(vendor, uuid, active);
    }

    @Transactional(readOnly = true)
    public List<KeyValueDto> driverKeyValue(SystemUser vendor) {
        return fleet.driverKeyValue(vendor);
    }

    @Transactional(readOnly = true)
    public List<KeyValueDto> vehicleKeyValue(SystemUser vendor) {
        return fleet.vehicleKeyValue(vendor);
    }

    // ---------------------------------------------------------------- helpers

    private ShopMaster shop(String uuid) {
        return shops.findByUuidAndDeletedFalse(uuid).orElseThrow(() -> new ResourceNotFoundException("record.notfound"));
    }

    private RestaurantMaster restaurant(String uuid) {
        return restaurants.findByUuidAndDeletedFalse(uuid).orElseThrow(() -> new ResourceNotFoundException("record.notfound"));
    }

    /** Blank = no vendor. Otherwise it must be an existing, active VENDOR login. */
    private SystemUser vendor(String uuid) {
        if (uuid == null || uuid.isBlank()) {
            return null;
        }
        SystemUser u = users.findByUuidAndDeletedFalse(uuid).orElseThrow(() -> new ResourceNotFoundException("vendor.notfound"));
        if (u.getUserType() != UserTypeEnum.VENDOR || !u.isActive()) {
            throw new BadRequestException("fleet.vendor.invalid");
        }
        return u;
    }

    private SystemUser required(SystemUser vendor) {
        if (vendor == null) {
            throw new BadRequestException("fleet.notlinked");
        }
        return vendor;
    }

    private static KeyValueDto toKv(SystemUser vendor) {
        return vendor == null ? null : new KeyValueDto(vendor.getUuid(), vendor.getFullName());
    }
}
