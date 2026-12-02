package com.bt.fretchain.primary.controller.partner.vendor;

import com.bt.fretchain.bean.ResponseData;
import com.bt.fretchain.exception.ForbiddenException;
import com.bt.fretchain.primary.controller._BaseController;
import com.bt.fretchain.primary.dto.FinanceDTO;
import com.bt.fretchain.primary.pojo.SystemUser;
import com.bt.fretchain.primary.pojo.Wallet;
import com.bt.fretchain.primary.pojo.enums.UserTypeEnum;
import com.bt.fretchain.primary.pojo.enums.WalletOwnerType;
import com.bt.fretchain.primary.serviceImpl.WalletService;
import com.bt.fretchain.primary.serviceImpl.WithdrawalService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/**
 * Fleet owner (vendor) login: the owner's wallet. Fretchain credits the owner's share of each delivery here and does not
 * split it between the owner and his drivers: that is managed by the fleet owner.
 */
@RestController
@RequestMapping("/partner/api/vendor-wallet")
@RequiredArgsConstructor
public class VendorWalletController extends _BaseController {

    private final WalletService wallets;
    private final WithdrawalService withdrawals;

    private Wallet wallet(SystemUser u) {
        if (u == null || u.getUserType() != UserTypeEnum.VENDOR) throw new ForbiddenException("access.denied");
        return wallets.wallet(WalletOwnerType.VENDOR, u.getRecordId(), u.getUuid(), u.getFullName());
    }

    @GetMapping
    public ResponseEntity<ResponseData> summary() {
        return ok(wallets.view(wallet(getLoggedInUser())), "record.fetched");
    }

    @PostMapping("/transactions/list")
    public ResponseEntity<ResponseData> transactions(@RequestBody FinanceDTO.TxnListRequest request) {
        return ok(wallets.transactions(wallet(getLoggedInUser()), request), "record.list.fetched");
    }

    @PostMapping("/withdrawals/list")
    public ResponseEntity<ResponseData> withdrawalList(@RequestBody FinanceDTO.WithdrawalListRequest request) {
        return ok(withdrawals.listForWallet(wallet(getLoggedInUser()), request), "record.list.fetched");
    }

    @PostMapping("/withdrawals")
    public ResponseEntity<ResponseData> withdraw(@RequestBody FinanceDTO.WithdrawalCreate request) {
        SystemUser user = getLoggedInUser();
        return ok(withdrawals.request(wallet(user), request, user.getFullName()), "record.saved");
    }

    private ResponseEntity<ResponseData> ok(Object data, String message) {
        return ResponseEntity.ok(ResponseData.builder().statusCode(200).message(message).data(data).build());
    }
}
