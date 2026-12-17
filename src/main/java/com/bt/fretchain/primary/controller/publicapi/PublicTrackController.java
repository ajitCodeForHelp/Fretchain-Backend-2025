package com.bt.fretchain.primary.controller.publicapi;

import com.bt.fretchain.bean.ResponseData;
import com.bt.fretchain.primary.serviceImpl.PublicSiteService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/** Public (no login): "Track your shipment" on the website. Needs the order number AND the mobile number used for the order. */
@RestController
@RequestMapping("/public/api/track")
@RequiredArgsConstructor
public class PublicTrackController {

    private final PublicSiteService service;

    private static String caller(HttpServletRequest r) {
        String f = r.getHeader("X-Forwarded-For");
        return f != null && !f.isBlank() ? f.split(",")[0].trim() : r.getRemoteAddr();
    }

    @GetMapping
    public ResponseEntity<ResponseData> track(@RequestParam String number, @RequestParam String mobile, HttpServletRequest request) {
        return ResponseEntity.ok(ResponseData.builder().statusCode(200).message("record.fetched")
                .data(service.track(caller(request), number, mobile)).build());
    }
}
