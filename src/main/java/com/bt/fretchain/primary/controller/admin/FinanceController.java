package com.bt.fretchain.primary.controller.admin;

import com.bt.fretchain.bean.ResponseData;
import com.bt.fretchain.primary.controller._BaseController;
import com.bt.fretchain.primary.dto.FinanceDTO;
import com.bt.fretchain.primary.pojo.SystemUser;
import com.bt.fretchain.primary.pojo.Wallet;
import com.bt.fretchain.primary.pojo.enums.WalletBalanceType;
import com.bt.fretchain.primary.pojo.enums.WalletTxnType;
import com.bt.fretchain.primary.serviceImpl.FinanceReportService;
import com.bt.fretchain.primary.serviceImpl.FinanceSettingService;
import com.bt.fretchain.primary.serviceImpl.WalletService;
import com.bt.fretchain.primary.serviceImpl.WithdrawalService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/**
 * Admin: commission and wallet rules, every wallet and its transaction history, the withdrawal queue and the financial report.
 * Only full admins reach /admin/api/wallet and /admin/api/withdrawal (money): admin staff roles do not include them.
 */
@RestController
@RequiredArgsConstructor
public class FinanceController extends _BaseController {

    private final com.bt.fretchain.primary.serviceImpl.PaymentMethodService paymentMethods;
    private final FinanceSettingService settings;
    private final WalletService wallets;
    private final WithdrawalService withdrawals;
    private final FinanceReportService report;
    private final com.bt.fretchain.primary.serviceImpl.PaymentService payments;
    private final com.bt.fretchain.primary.serviceImpl.FreightPricingService freightPricing;

    // ---- rules
    @GetMapping("/admin/api/settings/finance")
    public ResponseEntity<ResponseData> getSettings() {
        return ok(settings.get(), "record.fetched");
    }

    @PutMapping("/admin/api/settings/finance")
    public ResponseEntity<ResponseData> updateSettings(@RequestBody FinanceDTO.Settings request) {
        return ok(settings.update(request, getLoggedInUser()), "record.updated");
    }

    // ---- freight rates (helpers, equipment, waiting, surcharges)
    @GetMapping("/admin/api/settings/freight-pricing")
    public ResponseEntity<ResponseData> getFreightRates() {
        return ok(freightPricing.getRates(), "record.fetched");
    }

    @PutMapping("/admin/api/settings/freight-pricing")
    public ResponseEntity<ResponseData> updateFreightRates(@RequestBody FinanceDTO.FreightRates request) {
        return ok(freightPricing.updateRates(request, getLoggedInUser()), "record.updated");
    }

    // ---- payment methods per kind of order
    @GetMapping("/admin/api/settings/payment-methods")
    public ResponseEntity<ResponseData> paymentMethods() {
        return ok(paymentMethods.matrix(), "record.fetched");
    }

    @PutMapping("/admin/api/settings/payment-methods")
    public ResponseEntity<ResponseData> updatePaymentMethods(@RequestBody java.util.List<com.bt.fretchain.primary.serviceImpl.PaymentMethodService.Update> request) {
        return ok(paymentMethods.update(request), "record.updated");
    }

    // ---- wallets
    @GetMapping("/admin/api/wallet/report")
    public ResponseEntity<ResponseData> report() {
        return ok(report.report(), "record.fetched");
    }

    @PostMapping("/admin/api/wallet/list")
    public ResponseEntity<ResponseData> list(@RequestBody FinanceDTO.WalletListRequest request) {
        return ok(wallets.list(request), "record.list.fetched");
    }

    @GetMapping("/admin/api/wallet/{uuid}")
    public ResponseEntity<ResponseData> get(@PathVariable String uuid) {
        return ok(wallets.view(wallets.byUuid(uuid)), "record.fetched");
    }

    @PostMapping("/admin/api/wallet/{uuid}/transactions/list")
    public ResponseEntity<ResponseData> transactions(@PathVariable String uuid, @RequestBody FinanceDTO.TxnListRequest request) {
        return ok(wallets.transactions(wallets.byUuid(uuid), request), "record.list.fetched");
    }

    /** Cash a driver handed over, or a correction. Always recorded as a transaction with the admin's name. */
    @PostMapping("/admin/api/wallet/{uuid}/adjust")
    public ResponseEntity<ResponseData> adjust(@PathVariable String uuid, @RequestBody FinanceDTO.Adjustment request) {
        SystemUser admin = getLoggedInUser();
        Wallet w = wallets.byUuid(uuid);
        WalletTxnType type = request.getType() == WalletTxnType.CASH_SETTLEMENT ? WalletTxnType.CASH_SETTLEMENT : WalletTxnType.ADJUSTMENT;
        String note = request.getNote() == null || request.getNote().isBlank() ? "Admin " + type.name().toLowerCase() : request.getNote().trim();
        wallets.post(w, type, request.isCredit(), WalletBalanceType.AVAILABLE, request.getAmount(), type.name(), WalletService.OrderRef.NONE,
                note, null, null, null, admin.getFullName(), true);
        return ok(wallets.view(w), "record.updated");
    }

    // ---- customer top-ups (Orange Money)
    @PostMapping("/admin/api/wallet/payments/list")
    public ResponseEntity<ResponseData> paymentList(@RequestBody FinanceDTO.PaymentListRequest request) {
        return ok(payments.adminList(request), "record.list.fetched");
    }

    @PostMapping("/admin/api/wallet/payments/{reference}/recheck")
    public ResponseEntity<ResponseData> paymentRecheck(@PathVariable String reference) {
        return ok(payments.adminRecheck(reference), "record.updated");
    }

    // ---- withdrawals
    @PostMapping("/admin/api/withdrawal/list")
    public ResponseEntity<ResponseData> withdrawalList(@RequestBody FinanceDTO.WithdrawalListRequest request) {
        return ok(withdrawals.list(request), "record.list.fetched");
    }

    @GetMapping("/admin/api/withdrawal/{uuid}")
    public ResponseEntity<ResponseData> withdrawal(@PathVariable String uuid) {
        return ok(withdrawals.get(uuid), "record.fetched");
    }

    @PatchMapping("/admin/api/withdrawal/{uuid}/approve")
    public ResponseEntity<ResponseData> approve(@PathVariable String uuid, @RequestBody(required = false) FinanceDTO.WithdrawalDecision request) {
        return ok(withdrawals.approve(uuid, request, getLoggedInUser()), "status.updated");
    }

    @PatchMapping("/admin/api/withdrawal/{uuid}/reject")
    public ResponseEntity<ResponseData> reject(@PathVariable String uuid, @RequestBody FinanceDTO.WithdrawalDecision request) {
        return ok(withdrawals.reject(uuid, request, getLoggedInUser()), "status.updated");
    }

    @PatchMapping("/admin/api/withdrawal/{uuid}/pay")
    public ResponseEntity<ResponseData> pay(@PathVariable String uuid, @RequestBody FinanceDTO.WithdrawalDecision request) {
        return ok(withdrawals.markPaid(uuid, request, getLoggedInUser()), "status.updated");
    }

    private ResponseEntity<ResponseData> ok(Object data, String message) {
        return ResponseEntity.ok(ResponseData.builder().statusCode(200).message(message).data(data).build());
    }
}
