package com.bt.fretchain.primary.controller.partner.vendor;

import com.bt.fretchain.bean.ResponseData;
import com.bt.fretchain.primary.controller._BaseController;
import com.bt.fretchain.primary.serviceImpl.FleetDriverLedgerService;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.Setter;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDate;

/** The fleet owner's record of what each driver earned, was paid and holds. Tracking only; nothing here moves money. */
@RestController
@RequiredArgsConstructor
public class VendorDriverPayController extends _BaseController {

    private final FleetDriverLedgerService ledger;

    @Getter @Setter
    public static class TermsReq { private String model; private BigDecimal value; private LocalDate startDate; }

    @Getter @Setter
    public static class EntryReq { private String kind; private BigDecimal amount; private String method; private String note; private LocalDate date; }

    @GetMapping("/partner/api/vendor-driver-pay/summary")
    public ResponseEntity<ResponseData> summary() {
        return ok(ledger.summary(getLoggedInUser()), "record.list.fetched");
    }

    @GetMapping("/partner/api/vendor-driver-pay/{driverUuid}")
    public ResponseEntity<ResponseData> detail(@PathVariable String driverUuid) {
        return ok(ledger.detail(getLoggedInUser(), driverUuid), "record.fetched");
    }

    @PutMapping("/partner/api/vendor-driver-pay/{driverUuid}/terms")
    public ResponseEntity<ResponseData> terms(@PathVariable String driverUuid, @RequestBody TermsReq r) {
        return ok(ledger.setTerms(getLoggedInUser(), driverUuid, r.getModel(), r.getValue(), r.getStartDate()), "record.updated");
    }

    @PostMapping("/partner/api/vendor-driver-pay/{driverUuid}/entries")
    public ResponseEntity<ResponseData> add(@PathVariable String driverUuid, @RequestBody EntryReq r) {
        return ok(ledger.record(getLoggedInUser(), driverUuid, r.getKind(), r.getAmount(), r.getMethod(), r.getNote(), r.getDate()), "record.saved");
    }

    @DeleteMapping("/partner/api/vendor-driver-pay/entries/{entryUuid}")
    public ResponseEntity<ResponseData> remove(@PathVariable String entryUuid) {
        ledger.remove(getLoggedInUser(), entryUuid);
        return ok(null, "record.deleted");
    }

    private ResponseEntity<ResponseData> ok(Object data, String message) {
        return ResponseEntity.ok(ResponseData.builder().statusCode(200).message(message).data(data).build());
    }
}
