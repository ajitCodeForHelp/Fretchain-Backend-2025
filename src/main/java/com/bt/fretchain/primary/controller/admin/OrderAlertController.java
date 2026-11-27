package com.bt.fretchain.primary.controller.admin;

import com.bt.fretchain.bean.ResponseData;
import com.bt.fretchain.primary.serviceImpl.OrderAlertService;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;

/** New-order popup + sound in the admin panel: anything placed since the time the panel sends. */
@RestController
@RequestMapping("/admin/api/order-alert")
@RequiredArgsConstructor
public class OrderAlertController {

    private final OrderAlertService alerts;

    @GetMapping("/new")
    public ResponseEntity<ResponseData> latest(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime since) {
        return ResponseEntity.ok(ResponseData.builder().statusCode(200).message("record.list.fetched").data(alerts.forAdmin(since)).build());
    }
}
