package com.bt.fretchain.primary.controller.driver;

import com.bt.fretchain.bean.ResponseData;
import com.bt.fretchain.primary.pojo.Driver;
import com.bt.fretchain.primary.serviceImpl.FleetDriverLedgerService;
import com.bt.fretchain.security.JwtUserDetailsService;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.Setter;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/** A fleet driver's own record with his owner: earned, paid, cash held, and confirming what he received. */
@RestController
@RequestMapping("/driver/api/pay")
@RequiredArgsConstructor
public class DriverPayController {

    private final FleetDriverLedgerService ledger;
    private final JwtUserDetailsService userDetails;

    @Getter @Setter
    public static class Dispute { private String note; }

    @GetMapping
    public ResponseEntity<ResponseData> mine() {
        return ok(ledger.mine(userDetails.getLoggedInDriver()), "record.fetched");
    }

    @PatchMapping("/entries/{uuid}/confirm")
    public ResponseEntity<ResponseData> confirm(@PathVariable String uuid) {
        Driver d = userDetails.getLoggedInDriver();
        return ok(ledger.respond(d, uuid, true, null), "record.updated");
    }

    @PatchMapping("/entries/{uuid}/dispute")
    public ResponseEntity<ResponseData> dispute(@PathVariable String uuid, @RequestBody(required = false) Dispute r) {
        Driver d = userDetails.getLoggedInDriver();
        return ok(ledger.respond(d, uuid, false, r == null ? null : r.getNote()), "record.updated");
    }

    private ResponseEntity<ResponseData> ok(Object data, String message) {
        return ResponseEntity.ok(ResponseData.builder().statusCode(200).message(message).data(data).build());
    }
}
