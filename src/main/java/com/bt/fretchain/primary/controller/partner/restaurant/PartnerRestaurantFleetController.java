package com.bt.fretchain.primary.controller.partner.restaurant;

import com.bt.fretchain.bean.ResponseData;
import com.bt.fretchain.primary.controller._BaseController;
import com.bt.fretchain.primary.dto.DriverDTO;
import com.bt.fretchain.primary.dto.VehicleDTO;
import com.bt.fretchain.primary.pojo.RestaurantStaff;
import com.bt.fretchain.primary.pojo.SystemUser;
import com.bt.fretchain.primary.pojo.enums.RestaurantActivity;
import com.bt.fretchain.primary.serviceImpl.RestaurantAccessService;
import com.bt.fretchain.primary.serviceImpl.StoreFleetService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Restaurant login: the drivers and vehicles of the restaurant's own delivery fleet (the vendor the platform linked to the restaurant).
 * FLEET_VIEW to see, FLEET_ADD / FLEET_EDIT / FLEET_STATUS to change. Staff can add and correct drivers and vehicles;
 * the platform admin verifies them.
 */
@RestController
@RequestMapping("/partner/api/restaurant-fleet")
@RequiredArgsConstructor
public class PartnerRestaurantFleetController extends _BaseController {

    private final StoreFleetService fleet;
    private final RestaurantAccessService access;

    /** Whether the restaurant has a fleet at all (the web panel hides the menu when it does not). */
    @GetMapping("/info")
    public ResponseEntity<ResponseData> info() {
        RestaurantStaff staff = access.require(getLoggedInUser(), RestaurantActivity.FLEET_VIEW);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("linked", fleet.hasFleet(staff.getRestaurant()));
        m.put("name", fleet.hasFleet(staff.getRestaurant()) ? fleet.vendorOf(staff.getRestaurant()).getFullName() : null);
        return ok(m, "record.fetched");
    }

    // ---- vehicles
    @PostMapping("/vehicle/list")
    public ResponseEntity<ResponseData> vehicles(@RequestBody VehicleDTO.ListOrSearchData req) {
        return ok(fleet.vehicles(vendor(RestaurantActivity.FLEET_VIEW), req), "record.list.fetched");
    }

    @GetMapping("/vehicle/categories")
    public ResponseEntity<ResponseData> vehicleCategories(@RequestHeader(value = "Accept-Language", defaultValue = "en") String lang) {
        return ok(fleet.vehicleCategories(vendor(RestaurantActivity.FLEET_VIEW), lang), "record.dropdown.fetched");
    }

    @GetMapping("/vehicle/list-in-key-value")
    public ResponseEntity<ResponseData> vehicleKeyValue() {
        return ok(fleet.vehicleKeyValue(vendor(RestaurantActivity.FLEET_VIEW)), "record.dropdown.fetched");
    }

    @GetMapping("/vehicle/{uuid}")
    public ResponseEntity<ResponseData> vehicle(@PathVariable String uuid) {
        return ok(fleet.vehicle(vendor(RestaurantActivity.FLEET_VIEW), uuid), "record.fetched");
    }

    @PostMapping("/vehicle/save")
    public ResponseEntity<ResponseData> saveVehicle(@Valid @RequestBody VehicleDTO.SaveOrUpdate req) {
        return ok(fleet.saveVehicle(vendor(RestaurantActivity.FLEET_ADD), req), "record.saved");
    }

    @PutMapping("/vehicle/{uuid}")
    public ResponseEntity<ResponseData> updateVehicle(@PathVariable String uuid, @Valid @RequestBody VehicleDTO.SaveOrUpdate req) {
        return ok(fleet.updateVehicle(vendor(RestaurantActivity.FLEET_EDIT), uuid, req), "record.updated");
    }

    @PatchMapping("/vehicle/{uuid}/status")
    public ResponseEntity<ResponseData> vehicleStatus(@PathVariable String uuid, @RequestParam Boolean active) {
        fleet.vehicleStatus(vendor(RestaurantActivity.FLEET_STATUS), uuid, Boolean.TRUE.equals(active));
        return ok(null, "status.updated");
    }

    // ---- drivers
    @PostMapping("/driver/list")
    public ResponseEntity<ResponseData> drivers(@RequestBody DriverDTO.ListOrSearchData req) {
        return ok(fleet.drivers(vendor(RestaurantActivity.FLEET_VIEW), req), "record.list.fetched");
    }

    @GetMapping("/driver/list-in-key-value")
    public ResponseEntity<ResponseData> driverKeyValue() {
        return ok(fleet.driverKeyValue(vendor(RestaurantActivity.FLEET_VIEW)), "record.dropdown.fetched");
    }

    @GetMapping("/driver/{uuid}")
    public ResponseEntity<ResponseData> driver(@PathVariable String uuid) {
        return ok(fleet.driver(vendor(RestaurantActivity.FLEET_VIEW), uuid), "record.fetched");
    }

    @PostMapping("/driver/save")
    public ResponseEntity<ResponseData> saveDriver(@Valid @RequestBody DriverDTO.SaveOrUpdate req) {
        return ok(fleet.saveDriver(vendor(RestaurantActivity.FLEET_ADD), req), "record.saved");
    }

    @PutMapping("/driver/{uuid}")
    public ResponseEntity<ResponseData> updateDriver(@PathVariable String uuid, @Valid @RequestBody DriverDTO.SaveOrUpdate req) {
        return ok(fleet.updateDriver(vendor(RestaurantActivity.FLEET_EDIT), uuid, req), "record.updated");
    }

    @PatchMapping("/driver/{uuid}/status")
    public ResponseEntity<ResponseData> driverStatus(@PathVariable String uuid, @RequestParam Boolean active) {
        fleet.driverStatus(vendor(RestaurantActivity.FLEET_STATUS), uuid, Boolean.TRUE.equals(active));
        return ok(null, "status.updated");
    }

    /** Checks the permission, then returns the vendor login of the logged-in restaurant's fleet (400 when the restaurant has none). */
    private SystemUser vendor(RestaurantActivity activity) {
        RestaurantStaff staff = access.require(getLoggedInUser(), activity);
        return fleet.vendorOf(staff.getRestaurant());
    }

    private ResponseEntity<ResponseData> ok(Object data, String message) {
        return ResponseEntity.ok(ResponseData.builder().statusCode(200).message(message).data(data).build());
    }
}
