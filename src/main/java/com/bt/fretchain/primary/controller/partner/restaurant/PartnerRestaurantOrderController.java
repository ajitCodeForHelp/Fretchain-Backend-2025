package com.bt.fretchain.primary.controller.partner.restaurant;

import com.bt.fretchain.bean.ResponseData;
import com.bt.fretchain.primary.controller._BaseController;
import com.bt.fretchain.primary.dto.StoreOrderDTO;
import com.bt.fretchain.primary.pojo.RestaurantStaff;
import com.bt.fretchain.primary.pojo.SystemUser;
import com.bt.fretchain.primary.pojo.enums.RestaurantActivity;
import com.bt.fretchain.primary.pojo.enums.StoreType;
import com.bt.fretchain.primary.serviceImpl.RestaurantAccessService;
import com.bt.fretchain.primary.serviceImpl.OrderAlertService;
import com.bt.fretchain.primary.serviceImpl.StoreOrderPartnerService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/** Restaurant login: orders placed with the logged-in restaurant (ORDER_VIEW to see, ORDER_STATUS to change). */
@RestController
@RequestMapping("/partner/api/restaurant-order")
@RequiredArgsConstructor
public class PartnerRestaurantOrderController extends _BaseController {

    private final StoreOrderPartnerService service;
    private final OrderAlertService alerts;
    private final RestaurantAccessService access;

    @PostMapping("/list")
    public ResponseEntity<ResponseData> list(@Valid @RequestBody StoreOrderDTO.PartnerListRequest request) {
        RestaurantStaff staff = access.require(getLoggedInUser(), RestaurantActivity.ORDER_VIEW);
        return ok(service.list(StoreType.RESTAURANT, staff.getRestaurant().getRecordId(), request, access.has(staff, RestaurantActivity.ORDER_STATUS)), "record.list.fetched");
    }

    /** New-order popup + sound: orders placed with this store after `since` (the serverTime of the previous call). */
    @GetMapping("/alerts")
    public ResponseEntity<ResponseData> alerts(@RequestParam(required = false) @org.springframework.format.annotation.DateTimeFormat(iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE_TIME) java.time.LocalDateTime since) {
        RestaurantStaff staff = access.require(getLoggedInUser(), RestaurantActivity.ORDER_VIEW);
        return ok(alerts.forStore(StoreType.RESTAURANT, staff.getRestaurant().getRecordId(), since), "record.list.fetched");
    }

    @GetMapping("/summary")
    public ResponseEntity<ResponseData> summary() {
        RestaurantStaff staff = access.require(getLoggedInUser(), RestaurantActivity.ORDER_VIEW);
        return ok(service.summary(StoreType.RESTAURANT, staff.getRestaurant().getRecordId()), "record.fetched");
    }

    @GetMapping("/{uuid}")
    public ResponseEntity<ResponseData> detail(@PathVariable String uuid) {
        RestaurantStaff staff = access.require(getLoggedInUser(), RestaurantActivity.ORDER_VIEW);
        boolean canChange = access.has(staff, RestaurantActivity.ORDER_STATUS);
        return ok(service.detail(StoreType.RESTAURANT, staff.getRestaurant().getRecordId(), uuid, canChange), "record.fetched");
    }

    @PatchMapping("/{uuid}/status")
    public ResponseEntity<ResponseData> status(@PathVariable String uuid, @Valid @RequestBody StoreOrderDTO.StatusUpdate request) {
        SystemUser user = getLoggedInUser();
        RestaurantStaff staff = access.require(user, RestaurantActivity.ORDER_STATUS);
        return ok(service.updateStatus(StoreType.RESTAURANT, staff.getRestaurant().getRecordId(), uuid, request, user), "status.updated");
    }

    /** Ready drivers around the store, its own fleet first. Needs ORDER_STATUS. */
    @GetMapping("/{uuid}/drivers")
    public ResponseEntity<ResponseData> drivers(@PathVariable String uuid, @RequestParam(required = false) Double radiusKm) {
        RestaurantStaff staff = access.require(getLoggedInUser(), RestaurantActivity.ORDER_STATUS);
        return ok(service.storeDriverCandidates(StoreType.RESTAURANT, staff.getRestaurant().getRecordId(), uuid, radiusKm), "record.fetched");
    }

    /** Offer the order to a driver (empty driverUuid takes the driver off). */
    @PatchMapping("/{uuid}/driver")
    public ResponseEntity<ResponseData> assignDriver(@PathVariable String uuid, @RequestBody StoreOrderDTO.AssignDriver request) {
        SystemUser user = getLoggedInUser();
        RestaurantStaff staff = access.require(user, RestaurantActivity.ORDER_STATUS);
        return ok(service.storeAssignDriver(StoreType.RESTAURANT, staff.getRestaurant().getRecordId(), uuid, request.getDriverUuid(), user), "status.updated");
    }

    /** Dispatch to the nearest ready driver, the store's own fleet first. */
    @PatchMapping("/{uuid}/driver/auto")
    public ResponseEntity<ResponseData> autoAssignDriver(@PathVariable String uuid) {
        SystemUser user = getLoggedInUser();
        RestaurantStaff staff = access.require(user, RestaurantActivity.ORDER_STATUS);
        return ok(service.storeAutoAssign(StoreType.RESTAURANT, staff.getRestaurant().getRecordId(), uuid, user), "status.updated");
    }

    private ResponseEntity<ResponseData> ok(Object data, String message) {
        return ResponseEntity.ok(ResponseData.builder().statusCode(200).message(message).data(data).build());
    }
}
