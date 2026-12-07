package com.bt.fretchain.primary.controller.driver;

import com.bt.fretchain.bean.ResponseData;
import com.bt.fretchain.primary.dto.FinanceDTO;
import com.bt.fretchain.primary.pojo.Driver;
import com.bt.fretchain.primary.pojo.Wallet;
import com.bt.fretchain.primary.pojo.enums.WalletOwnerType;
import com.bt.fretchain.primary.serviceImpl.WalletService;
import com.bt.fretchain.primary.serviceImpl.WithdrawalService;
import com.bt.fretchain.security.JwtUserDetailsService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/**
 * The driver app: wallet (available / pending / withdrawn), history and manual withdrawal requests. An independent driver
 * is credited here; the earnings of a fleet owner's drivers go to the fleet owner's wallet.
 */
@RestController
@RequestMapping("/driver/api/wallet")
@RequiredArgsConstructor
public class DriverWalletController {

    private final WalletService wallets;
    private final WithdrawalService withdrawals;
    private final JwtUserDetailsService userDetails;

    private Wallet wallet() {
        Driver d = userDetails.getLoggedInDriver();
        // a fleet owner's driver is paid by the owner: no wallet is made for him (his record is /driver/api/pay)
        if (d.getVendor() != null) throw new com.bt.fretchain.exception.ForbiddenException("access.denied");
        return wallets.wallet(WalletOwnerType.DRIVER, d.getRecordId(), d.getUuid(), d.getFullName());
    }

    @GetMapping
    public ResponseEntity<ResponseData> summary() {
        return ok(wallets.view(wallet()), "record.fetched");
    }

    @PostMapping("/transactions/list")
    public ResponseEntity<ResponseData> transactions(@RequestBody FinanceDTO.TxnListRequest request) {
        return ok(wallets.transactions(wallet(), request), "record.list.fetched");
    }

    @PostMapping("/withdrawals/list")
    public ResponseEntity<ResponseData> withdrawalList(@RequestBody FinanceDTO.WithdrawalListRequest request) {
        return ok(withdrawals.listForWallet(wallet(), request), "record.list.fetched");
    }

    @PostMapping("/withdrawals")
    public ResponseEntity<ResponseData> withdraw(@RequestBody FinanceDTO.WithdrawalCreate request) {
        Driver d = userDetails.getLoggedInDriver();
        return ok(withdrawals.request(wallet(), request, d.getFullName()), "record.saved");
    }

    private ResponseEntity<ResponseData> ok(Object data, String message) {
        return ResponseEntity.ok(ResponseData.builder().statusCode(200).message(message).data(data).build());
    }
}
