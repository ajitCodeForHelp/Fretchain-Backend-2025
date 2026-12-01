package com.bt.fretchain.primary.controller.partner.restaurant;

import com.bt.fretchain.bean.ResponseData;
import com.bt.fretchain.primary.controller._BaseController;
import com.bt.fretchain.primary.dto.CouponDTO;
import com.bt.fretchain.primary.pojo.RestaurantStaff;
import com.bt.fretchain.primary.pojo.SystemUser;
import com.bt.fretchain.primary.pojo.enums.RestaurantActivity;
import com.bt.fretchain.primary.serviceImpl.CouponServiceImpl;
import com.bt.fretchain.primary.serviceImpl.RestaurantAccessService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/**
 * Restaurant login: its own coupons. A coupon created here works for this restaurant's orders only and the restaurant funds the
 * discount. COUPON_VIEW to see, COUPON_ADD / COUPON_EDIT / COUPON_STATUS to change.
 */
@RestController
@RequestMapping("/partner/api/restaurant-coupon")
@RequiredArgsConstructor
public class PartnerRestaurantCouponController extends _BaseController {

    private final CouponServiceImpl coupons;
    private final RestaurantAccessService access;

    @PostMapping("/list")
    public ResponseEntity<ResponseData> list(@RequestBody CouponDTO.ListOrSearchData request) {
        RestaurantStaff staff = access.require(getLoggedInUser(), RestaurantActivity.COUPON_VIEW);
        return ok(coupons.listForStore(null, staff.getRestaurant(), request), "record.list.fetched");
    }

    @GetMapping("/{uuid}")
    public ResponseEntity<ResponseData> get(@PathVariable String uuid) {
        RestaurantStaff staff = access.require(getLoggedInUser(), RestaurantActivity.COUPON_VIEW);
        return ok(coupons.getForStore(null, staff.getRestaurant(), uuid), "record.fetched");
    }

    @PostMapping("/save")
    public ResponseEntity<ResponseData> save(@Valid @RequestBody CouponDTO.SaveOrUpdate request) {
        SystemUser user = getLoggedInUser();
        RestaurantStaff staff = access.require(user, RestaurantActivity.COUPON_ADD);
        return ok(coupons.saveForStore(null, staff.getRestaurant(), request, user), "record.saved");
    }

    @PutMapping("/{uuid}")
    public ResponseEntity<ResponseData> update(@PathVariable String uuid, @Valid @RequestBody CouponDTO.SaveOrUpdate request) {
        SystemUser user = getLoggedInUser();
        RestaurantStaff staff = access.require(user, RestaurantActivity.COUPON_EDIT);
        return ok(coupons.updateForStore(null, staff.getRestaurant(), uuid, request, user), "record.updated");
    }

    @PatchMapping("/{uuid}/status")
    public ResponseEntity<ResponseData> status(@PathVariable String uuid, @RequestParam Boolean active) {
        SystemUser user = getLoggedInUser();
        RestaurantStaff staff = access.require(user, RestaurantActivity.COUPON_STATUS);
        coupons.statusForStore(null, staff.getRestaurant(), uuid, Boolean.TRUE.equals(active), user);
        return ok(null, "status.updated");
    }

    private ResponseEntity<ResponseData> ok(Object data, String message) {
        return ResponseEntity.ok(ResponseData.builder().statusCode(200).message(message).data(data).build());
    }
}
