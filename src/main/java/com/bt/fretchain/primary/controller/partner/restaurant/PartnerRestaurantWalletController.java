package com.bt.fretchain.primary.controller.partner.restaurant;

import com.bt.fretchain.bean.ResponseData;
import com.bt.fretchain.primary.controller._BaseController;
import com.bt.fretchain.primary.dto.FinanceDTO;
import com.bt.fretchain.primary.pojo.RestaurantStaff;
import com.bt.fretchain.primary.pojo.SystemUser;
import com.bt.fretchain.primary.pojo.Wallet;
import com.bt.fretchain.primary.pojo.enums.RestaurantActivity;
import com.bt.fretchain.primary.pojo.enums.WalletOwnerType;
import com.bt.fretchain.primary.serviceImpl.RestaurantAccessService;
import com.bt.fretchain.primary.serviceImpl.WalletService;
import com.bt.fretchain.primary.serviceImpl.WithdrawalService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/** Restaurant login: the restaurant's wallet (earnings, pending, withdrawn), its history and manual withdrawal requests. */
@RestController
@RequestMapping("/partner/api/restaurant-wallet")
@RequiredArgsConstructor
public class PartnerRestaurantWalletController extends _BaseController {

    private final WalletService wallets;
    private final WithdrawalService withdrawals;
    private final RestaurantAccessService access;

    private Wallet wallet(RestaurantStaff staff) {
        var s = staff.getRestaurant();
        return wallets.wallet(WalletOwnerType.RESTAURANT, s.getRecordId(), s.getUuid(), s.getNameEn());
    }

    @GetMapping
    public ResponseEntity<ResponseData> summary() {
        RestaurantStaff staff = access.require(getLoggedInUser(), RestaurantActivity.WALLET_VIEW);
        return ok(wallets.view(wallet(staff)), "record.fetched");
    }

    @PostMapping("/transactions/list")
    public ResponseEntity<ResponseData> transactions(@RequestBody FinanceDTO.TxnListRequest request) {
        RestaurantStaff staff = access.require(getLoggedInUser(), RestaurantActivity.WALLET_VIEW);
        return ok(wallets.transactions(wallet(staff), request), "record.list.fetched");
    }

    @PostMapping("/withdrawals/list")
    public ResponseEntity<ResponseData> withdrawalList(@RequestBody FinanceDTO.WithdrawalListRequest request) {
        RestaurantStaff staff = access.require(getLoggedInUser(), RestaurantActivity.WALLET_VIEW);
        return ok(withdrawals.listForWallet(wallet(staff), request), "record.list.fetched");
    }

    @PostMapping("/withdrawals")
    public ResponseEntity<ResponseData> withdraw(@RequestBody FinanceDTO.WithdrawalCreate request) {
        SystemUser user = getLoggedInUser();
        RestaurantStaff staff = access.require(user, RestaurantActivity.WALLET_ADD);
        return ok(withdrawals.request(wallet(staff), request, user.getFullName()), "record.saved");
    }

    private ResponseEntity<ResponseData> ok(Object data, String message) {
        return ResponseEntity.ok(ResponseData.builder().statusCode(200).message(message).data(data).build());
    }
}
