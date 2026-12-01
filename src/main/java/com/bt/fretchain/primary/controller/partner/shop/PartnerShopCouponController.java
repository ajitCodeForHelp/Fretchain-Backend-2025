package com.bt.fretchain.primary.controller.partner.shop;

import com.bt.fretchain.bean.ResponseData;
import com.bt.fretchain.primary.controller._BaseController;
import com.bt.fretchain.primary.dto.CouponDTO;
import com.bt.fretchain.primary.pojo.ShopStaff;
import com.bt.fretchain.primary.pojo.SystemUser;
import com.bt.fretchain.primary.pojo.enums.ShopActivity;
import com.bt.fretchain.primary.serviceImpl.CouponServiceImpl;
import com.bt.fretchain.primary.serviceImpl.ShopAccessService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/**
 * Shop login: its own coupons. A coupon created here works for this shop's orders only and the shop funds the
 * discount. COUPON_VIEW to see, COUPON_ADD / COUPON_EDIT / COUPON_STATUS to change.
 */
@RestController
@RequestMapping("/partner/api/shop-coupon")
@RequiredArgsConstructor
public class PartnerShopCouponController extends _BaseController {

    private final CouponServiceImpl coupons;
    private final ShopAccessService access;

    @PostMapping("/list")
    public ResponseEntity<ResponseData> list(@RequestBody CouponDTO.ListOrSearchData request) {
        ShopStaff staff = access.require(getLoggedInUser(), ShopActivity.COUPON_VIEW);
        return ok(coupons.listForStore(staff.getShop(), null, request), "record.list.fetched");
    }

    @GetMapping("/{uuid}")
    public ResponseEntity<ResponseData> get(@PathVariable String uuid) {
        ShopStaff staff = access.require(getLoggedInUser(), ShopActivity.COUPON_VIEW);
        return ok(coupons.getForStore(staff.getShop(), null, uuid), "record.fetched");
    }

    @PostMapping("/save")
    public ResponseEntity<ResponseData> save(@Valid @RequestBody CouponDTO.SaveOrUpdate request) {
        SystemUser user = getLoggedInUser();
        ShopStaff staff = access.require(user, ShopActivity.COUPON_ADD);
        return ok(coupons.saveForStore(staff.getShop(), null, request, user), "record.saved");
    }

    @PutMapping("/{uuid}")
    public ResponseEntity<ResponseData> update(@PathVariable String uuid, @Valid @RequestBody CouponDTO.SaveOrUpdate request) {
        SystemUser user = getLoggedInUser();
        ShopStaff staff = access.require(user, ShopActivity.COUPON_EDIT);
        return ok(coupons.updateForStore(staff.getShop(), null, uuid, request, user), "record.updated");
    }

    @PatchMapping("/{uuid}/status")
    public ResponseEntity<ResponseData> status(@PathVariable String uuid, @RequestParam Boolean active) {
        SystemUser user = getLoggedInUser();
        ShopStaff staff = access.require(user, ShopActivity.COUPON_STATUS);
        coupons.statusForStore(staff.getShop(), null, uuid, Boolean.TRUE.equals(active), user);
        return ok(null, "status.updated");
    }

    private ResponseEntity<ResponseData> ok(Object data, String message) {
        return ResponseEntity.ok(ResponseData.builder().statusCode(200).message(message).data(data).build());
    }
}
