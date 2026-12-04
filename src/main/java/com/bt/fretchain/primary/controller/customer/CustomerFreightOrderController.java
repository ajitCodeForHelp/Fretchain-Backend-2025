package com.bt.fretchain.primary.controller.customer;

import com.bt.fretchain.bean.ResponseData;
import com.bt.fretchain.primary.controller._BaseController;
import com.bt.fretchain.primary.dto.CustomerFreightOrderDTO;
import com.bt.fretchain.primary.pojo.SystemUser;
import com.bt.fretchain.primary.service.CustomerFreightOrderService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/customer/api/freight-order")
@RequiredArgsConstructor
public class CustomerFreightOrderController extends _BaseController {

    private final com.bt.fretchain.primary.serviceImpl.FreightPricingService pricingService;
    private final com.bt.fretchain.primary.serviceImpl.FreightCouponService couponService;
    private final CustomerFreightOrderService customerFreightOrderService;

    private final com.bt.fretchain.primary.serviceImpl.CustomerFreightTrackService trackService;

    @PostMapping("/estimate")
    public ResponseEntity<ResponseData> estimate(
            @Valid @RequestBody CustomerFreightOrderDTO.EstimateRequest request
    ) {
        return ResponseEntity.ok(
                ResponseData.builder()
                        .statusCode(200)
                        .message("fare.estimated")
                        .data(customerFreightOrderService.estimate(request))
                        .build()
        );
    }

    @PostMapping("/" +
            "save-draft")
    public ResponseEntity<ResponseData> saveDraft(
            @Valid @RequestBody CustomerFreightOrderDTO.CreateDraftRequest request
    ) {
        SystemUser user = getLoggedInUser();

        return ResponseEntity.ok(
                ResponseData.builder()
                        .statusCode(200)
                        .message("order.draft.saved")
                        .data(customerFreightOrderService.createDraft(request, user))
                        .build()
        );
    }

    @PutMapping("/{orderUuid}/update-draft")
    public ResponseEntity<ResponseData> updateDraft(
            @PathVariable String orderUuid,
            @Valid @RequestBody CustomerFreightOrderDTO.UpdateDraftRequest request
    ) {
        SystemUser user = getLoggedInUser();

        return ResponseEntity.ok(
                ResponseData.builder()
                        .statusCode(200)
                        .message("order.draft.updated")
                        .data(customerFreightOrderService.updateDraft(orderUuid, request, user))
                        .build()
        );
    }

    @GetMapping("/{orderUuid}")
    public ResponseEntity<ResponseData> orderDetail(
            @PathVariable String orderUuid
    ) {

        SystemUser user = getLoggedInUser();

        return ResponseEntity.ok(
                ResponseData.builder()
                        .statusCode(200)
                        .message("order.detail.fetched")
                        .data(customerFreightOrderService.orderDetail(orderUuid, user))
                        .build()
        );
    }

    /** How each machine is charged (once per job or per hour), so the order form knows which ones ask for hours. */
    @GetMapping("/equipment-rules")
    public ResponseEntity<ResponseData> equipmentRules() {
        var r = pricingService.rules();
        java.util.Map<String, Object> m = new java.util.LinkedHashMap<>();
        m.put("forklift", java.util.Map.of("fee", r.getForkliftFee() == null ? 0 : r.getForkliftFee(), "perHour", r.getForkliftUnit() == com.bt.fretchain.primary.pojo.enums.ChargeUnit.PER_HOUR));
        m.put("crane", java.util.Map.of("fee", r.getCraneFee() == null ? 0 : r.getCraneFee(), "perHour", r.getCraneUnit() == com.bt.fretchain.primary.pojo.enums.ChargeUnit.PER_HOUR));
        m.put("trolley", java.util.Map.of("fee", r.getTrolleyFee() == null ? 0 : r.getTrolleyFee(), "perHour", r.getTrolleyUnit() == com.bt.fretchain.primary.pojo.enums.ChargeUnit.PER_HOUR));
        return ResponseEntity.ok(ResponseData.builder().statusCode(200).message("record.fetched").data(m).build());
    }

    /** Coupons the customer can apply to a freight order. */
    @GetMapping("/coupons")
    public ResponseEntity<ResponseData> coupons() {
        return ResponseEntity.ok(ResponseData.builder().statusCode(200).message("record.fetched")
                .data(couponService.available(getLoggedInUser())).build());
    }

    @PostMapping("/{orderUuid}/place-order")
    public ResponseEntity<ResponseData> placeOrder(
            @PathVariable String orderUuid,
            @RequestBody(required = false) com.bt.fretchain.primary.dto.CustomerFreightOrderDTO.PlaceRequest body
    ) {

        SystemUser user = getLoggedInUser();

        return ResponseEntity.ok(
                ResponseData.builder()
                        .statusCode(200)
                        .message("order.placed")
                        .data(customerFreightOrderService.placeOrder(orderUuid, user, body != null && body.isUseWallet()))
                        .build()
        );
    }


    @GetMapping("/draft")
    public ResponseEntity<ResponseData> getDraftOrder(
            @RequestParam String categoryUuid,
            @RequestParam(required = false) String subCategoryUuid
    ) {

        SystemUser customer = getLoggedInUser();

        return ResponseEntity.ok(
                ResponseData.builder()
                        .statusCode(200)
                        .message("record.fetched")
                        .data(
                                customerFreightOrderService.getDraftOrder(
                                        customer,
                                        categoryUuid,
                                        subCategoryUuid
                                )
                        )
                        .build()
        );
    }

    /** My freight orders: in progress (active=true) or past (active=false). Drafts are not listed. */
    @PostMapping("/my-orders")
    public ResponseEntity<ResponseData> myOrders(@jakarta.validation.Valid @RequestBody com.bt.fretchain.primary.dto.FreightTrackDTO.ListRequest request) {
        return ResponseEntity.ok(ResponseData.builder().statusCode(200).message("record.list.fetched")
                .data(trackService.list(request, getLoggedInUser())).build());
    }

    /** Live tracking: status, steps, driver, pickup and every drop, timeline. */
    @GetMapping("/{orderUuid}/track")
    public ResponseEntity<ResponseData> track(@PathVariable String orderUuid) {
        return ResponseEntity.ok(ResponseData.builder().statusCode(200).message("record.fetched")
                .data(trackService.track(orderUuid, getLoggedInUser())).build());
    }

    /** Cancel an order that has no driver yet. */
    @PostMapping("/{orderUuid}/cancel")
    public ResponseEntity<ResponseData> cancel(@PathVariable String orderUuid,
                                               @RequestBody(required = false) com.bt.fretchain.primary.dto.FreightTrackDTO.CancelRequest request) {
        return ResponseEntity.ok(ResponseData.builder().statusCode(200).message("status.updated")
                .data(trackService.cancel(orderUuid, request == null ? null : request.getReason(), getLoggedInUser())).build());
    }
}
