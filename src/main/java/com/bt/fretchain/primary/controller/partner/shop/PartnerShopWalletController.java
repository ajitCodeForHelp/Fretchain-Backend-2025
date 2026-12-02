package com.bt.fretchain.primary.controller.partner.shop;

import com.bt.fretchain.bean.ResponseData;
import com.bt.fretchain.primary.controller._BaseController;
import com.bt.fretchain.primary.dto.FinanceDTO;
import com.bt.fretchain.primary.pojo.ShopStaff;
import com.bt.fretchain.primary.pojo.SystemUser;
import com.bt.fretchain.primary.pojo.Wallet;
import com.bt.fretchain.primary.pojo.enums.ShopActivity;
import com.bt.fretchain.primary.pojo.enums.WalletOwnerType;
import com.bt.fretchain.primary.serviceImpl.ShopAccessService;
import com.bt.fretchain.primary.serviceImpl.WalletService;
import com.bt.fretchain.primary.serviceImpl.WithdrawalService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/** Shop login: the shop's wallet (earnings, pending, withdrawn), its history and manual withdrawal requests. */
@RestController
@RequestMapping("/partner/api/shop-wallet")
@RequiredArgsConstructor
public class PartnerShopWalletController extends _BaseController {

    private final WalletService wallets;
    private final WithdrawalService withdrawals;
    private final ShopAccessService access;

    private Wallet wallet(ShopStaff staff) {
        var s = staff.getShop();
        return wallets.wallet(WalletOwnerType.SHOP, s.getRecordId(), s.getUuid(), s.getNameEn());
    }

    @GetMapping
    public ResponseEntity<ResponseData> summary() {
        ShopStaff staff = access.require(getLoggedInUser(), ShopActivity.WALLET_VIEW);
        return ok(wallets.view(wallet(staff)), "record.fetched");
    }

    @PostMapping("/transactions/list")
    public ResponseEntity<ResponseData> transactions(@RequestBody FinanceDTO.TxnListRequest request) {
        ShopStaff staff = access.require(getLoggedInUser(), ShopActivity.WALLET_VIEW);
        return ok(wallets.transactions(wallet(staff), request), "record.list.fetched");
    }

    @PostMapping("/withdrawals/list")
    public ResponseEntity<ResponseData> withdrawalList(@RequestBody FinanceDTO.WithdrawalListRequest request) {
        ShopStaff staff = access.require(getLoggedInUser(), ShopActivity.WALLET_VIEW);
        return ok(withdrawals.listForWallet(wallet(staff), request), "record.list.fetched");
    }

    @PostMapping("/withdrawals")
    public ResponseEntity<ResponseData> withdraw(@RequestBody FinanceDTO.WithdrawalCreate request) {
        SystemUser user = getLoggedInUser();
        ShopStaff staff = access.require(user, ShopActivity.WALLET_ADD);
        return ok(withdrawals.request(wallet(staff), request, user.getFullName()), "record.saved");
    }

    private ResponseEntity<ResponseData> ok(Object data, String message) {
        return ResponseEntity.ok(ResponseData.builder().statusCode(200).message(message).data(data).build());
    }
}
