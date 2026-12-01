package com.bt.fretchain.primary.controller.partner.shop;

import com.bt.fretchain.bean.ResponseData;
import com.bt.fretchain.primary.controller._BaseController;
import com.bt.fretchain.primary.dto.StoreOrderDTO;
import com.bt.fretchain.primary.pojo.ShopStaff;
import com.bt.fretchain.primary.pojo.SystemUser;
import com.bt.fretchain.primary.pojo.enums.ShopActivity;
import com.bt.fretchain.primary.pojo.enums.StoreType;
import com.bt.fretchain.primary.serviceImpl.ShopAccessService;
import com.bt.fretchain.primary.serviceImpl.OrderAlertService;
import com.bt.fretchain.primary.serviceImpl.StoreOrderPartnerService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/** Shop login: orders placed with the logged-in shop (ORDER_VIEW to see, ORDER_STATUS to change). */
@RestController
@RequestMapping("/partner/api/shop-order")
@RequiredArgsConstructor
public class PartnerShopOrderController extends _BaseController {

    private final StoreOrderPartnerService service;
    private final OrderAlertService alerts;
    private final ShopAccessService access;

    @PostMapping("/list")
    public ResponseEntity<ResponseData> list(@Valid @RequestBody StoreOrderDTO.PartnerListRequest request) {
        ShopStaff staff = access.require(getLoggedInUser(), ShopActivity.ORDER_VIEW);
        return ok(service.list(StoreType.SHOP, staff.getShop().getRecordId(), request, access.has(staff, ShopActivity.ORDER_STATUS)), "record.list.fetched");
    }

    /** New-order popup + sound: orders placed with this store after `since` (the serverTime of the previous call). */
    @GetMapping("/alerts")
    public ResponseEntity<ResponseData> alerts(@RequestParam(required = false) @org.springframework.format.annotation.DateTimeFormat(iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE_TIME) java.time.LocalDateTime since) {
        ShopStaff staff = access.require(getLoggedInUser(), ShopActivity.ORDER_VIEW);
        return ok(alerts.forStore(StoreType.SHOP, staff.getShop().getRecordId(), since), "record.list.fetched");
    }

    @GetMapping("/summary")
    public ResponseEntity<ResponseData> summary() {
        ShopStaff staff = access.require(getLoggedInUser(), ShopActivity.ORDER_VIEW);
        return ok(service.summary(StoreType.SHOP, staff.getShop().getRecordId()), "record.fetched");
    }

    @GetMapping("/{uuid}")
    public ResponseEntity<ResponseData> detail(@PathVariable String uuid) {
        ShopStaff staff = access.require(getLoggedInUser(), ShopActivity.ORDER_VIEW);
        boolean canChange = access.has(staff, ShopActivity.ORDER_STATUS);
        return ok(service.detail(StoreType.SHOP, staff.getShop().getRecordId(), uuid, canChange), "record.fetched");
    }

    @PatchMapping("/{uuid}/status")
    public ResponseEntity<ResponseData> status(@PathVariable String uuid, @Valid @RequestBody StoreOrderDTO.StatusUpdate request) {
        SystemUser user = getLoggedInUser();
        ShopStaff staff = access.require(user, ShopActivity.ORDER_STATUS);
        return ok(service.updateStatus(StoreType.SHOP, staff.getShop().getRecordId(), uuid, request, user), "status.updated");
    }

    /** Ready drivers around the store, its own fleet first. Needs ORDER_STATUS. */
    @GetMapping("/{uuid}/drivers")
    public ResponseEntity<ResponseData> drivers(@PathVariable String uuid, @RequestParam(required = false) Double radiusKm) {
        ShopStaff staff = access.require(getLoggedInUser(), ShopActivity.ORDER_STATUS);
        return ok(service.storeDriverCandidates(StoreType.SHOP, staff.getShop().getRecordId(), uuid, radiusKm), "record.fetched");
    }

    /** Offer the order to a driver (empty driverUuid takes the driver off). */
    @PatchMapping("/{uuid}/driver")
    public ResponseEntity<ResponseData> assignDriver(@PathVariable String uuid, @RequestBody StoreOrderDTO.AssignDriver request) {
        SystemUser user = getLoggedInUser();
        ShopStaff staff = access.require(user, ShopActivity.ORDER_STATUS);
        return ok(service.storeAssignDriver(StoreType.SHOP, staff.getShop().getRecordId(), uuid, request.getDriverUuid(), user), "status.updated");
    }

    /** Dispatch to the nearest ready driver, the store's own fleet first. */
    @PatchMapping("/{uuid}/driver/auto")
    public ResponseEntity<ResponseData> autoAssignDriver(@PathVariable String uuid) {
        SystemUser user = getLoggedInUser();
        ShopStaff staff = access.require(user, ShopActivity.ORDER_STATUS);
        return ok(service.storeAutoAssign(StoreType.SHOP, staff.getShop().getRecordId(), uuid, user), "status.updated");
    }

    private ResponseEntity<ResponseData> ok(Object data, String message) {
        return ResponseEntity.ok(ResponseData.builder().statusCode(200).message(message).data(data).build());
    }
}
