package com.bt.fretchain.primary.controller.customer;

import com.bt.fretchain.bean.ResponseData;
import com.bt.fretchain.exception.ForbiddenException;
import com.bt.fretchain.primary.controller._BaseController;
import com.bt.fretchain.primary.dto.FinanceDTO;
import com.bt.fretchain.primary.pojo.SystemUser;
import com.bt.fretchain.primary.pojo.Wallet;
import com.bt.fretchain.primary.pojo.enums.UserTypeEnum;
import com.bt.fretchain.primary.pojo.enums.WalletOwnerType;
import com.bt.fretchain.primary.serviceImpl.PaymentService;
import com.bt.fretchain.primary.serviceImpl.WalletService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/** Customer app: wallet balance, history and top-up with Orange Money. Needs a customer login. */
@RestController
@RequestMapping("/customer/api/wallet")
@RequiredArgsConstructor
public class CustomerWalletController extends _BaseController {

    private final WalletService wallets;
    private final PaymentService payments;
    private final com.bt.fretchain.primary.serviceImpl.PaymentMethodService paymentMethods;

    private Wallet wallet(SystemUser u) {
        if (u == null || u.getUserType() != UserTypeEnum.CUSTOMER) throw new ForbiddenException("access.denied");
        return wallets.wallet(WalletOwnerType.CUSTOMER, u.getRecordId(), u.getUuid(), u.getFullName());
    }

    @GetMapping
    public ResponseEntity<ResponseData> summary() {
        return ok(wallets.view(wallet(getLoggedInUser())), "record.fetched");
    }

    /** Is top-up available on this server, and the allowed amounts. */
    @GetMapping("/config")
    public ResponseEntity<ResponseData> config() {
        return ok(payments.config(), "record.fetched");
    }

    /** The payment methods to show for a kind of order (SHOP, RESTAURANT or FREIGHT): only those the admin switched on. */
    @GetMapping("/methods")
    public ResponseEntity<ResponseData> methods(@RequestParam com.bt.fretchain.primary.pojo.enums.PaymentOrderType orderType) {
        return ok(paymentMethods.offered(orderType), "record.fetched");
    }

    @PostMapping("/transactions/list")
    public ResponseEntity<ResponseData> transactions(@RequestBody FinanceDTO.TxnListRequest request) {
        return ok(wallets.transactions(wallet(getLoggedInUser()), request), "record.list.fetched");
    }

    /** Sends the Orange Money prompt to the customer's phone. */
    @PostMapping("/topup")
    public ResponseEntity<ResponseData> topup(@RequestBody FinanceDTO.TopupRequest request) {
        return ok(payments.startTopup(getLoggedInUser(), request), "payment.requested");
    }

    /** Poll this while the customer confirms on the phone. */
    @GetMapping("/topup/{reference}")
    public ResponseEntity<ResponseData> topupStatus(@PathVariable String reference) {
        return ok(payments.statusOf(reference, getLoggedInUser()), "record.fetched");
    }

    @GetMapping("/topups")
    public ResponseEntity<ResponseData> recent() {
        return ok(payments.recent(getLoggedInUser()), "record.list.fetched");
    }

    private ResponseEntity<ResponseData> ok(Object data, String message) {
        return ResponseEntity.ok(ResponseData.builder().statusCode(200).message(message).data(data).build());
    }
}
