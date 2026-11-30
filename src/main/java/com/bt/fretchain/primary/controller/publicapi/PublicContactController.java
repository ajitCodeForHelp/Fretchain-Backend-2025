package com.bt.fretchain.primary.controller.publicapi;

import com.bt.fretchain.bean.ResponseData;
import com.bt.fretchain.primary.dto.ContactDTO;
import com.bt.fretchain.primary.serviceImpl.ContactService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/** Public (no login): the website's contact, quote and partner forms. Saved, then emailed to the company mailbox. */
@RestController
@RequestMapping("/public/api/contact")
@RequiredArgsConstructor
public class PublicContactController {

    private final ContactService service;

    @PostMapping
    public ResponseEntity<ResponseData> send(@RequestBody ContactDTO.Request request, HttpServletRequest http) {
        return ResponseEntity.ok(ResponseData.builder().statusCode(200).message("contact.received")
                .data(service.receive(request, clientIp(http), http.getHeader("User-Agent"))).build());
    }

    /** The visitor's address: nginx passes it in X-Forwarded-For / X-Real-IP. */
    private static String clientIp(HttpServletRequest http) {
        String xff = http.getHeader("X-Forwarded-For");
        if (xff != null && !xff.isBlank()) return xff.split(",")[0].trim();
        String real = http.getHeader("X-Real-IP");
        if (real != null && !real.isBlank()) return real.trim();
        return http.getRemoteAddr();
    }
}
