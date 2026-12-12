package com.bt.fretchain.primary.controller.publicapi;

import com.bt.fretchain.primary.serviceImpl.PaymentService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * Orange Money calls this (notifUrl) when a payment changes. The call is not signed, so NOTHING in it is believed: the payToken
 * only tells us which payment to look at, and the result is read from Orange's status API. Always answers 200.
 */
@Slf4j
@RestController
@RequiredArgsConstructor
@RequestMapping("/public/api/payments/orange")
public class OrangeMoneyNotifyController {

    private final PaymentService payments;
    private final ObjectMapper mapper = new ObjectMapper();

    @PostMapping("/notify")
    public ResponseEntity<Map<String, Object>> notifyChange(@RequestBody(required = false) String body, jakarta.servlet.http.HttpServletRequest request) {
        String shown = body == null ? "(empty)" : body.replaceAll("(?i)(\"(?:pin|password|access_token|token|authorization)\"\\s*:\\s*\")[^\"]*(\")", "$1***$2");
        log.info("[OrangeMoney] CALLBACK received from {} ({} bytes): {}", request.getRemoteAddr(), body == null ? 0 : body.length(),
                shown.length() > 2000 ? shown.substring(0, 2000) + "..." : shown);
        try {
            if (body != null && body.length() < 20_000) {
                JsonNode root = mapper.readTree(body);
                String token = find(root, "payToken");
                payments.onNotification(token);
            }
        } catch (Exception e) {
            log.warn("[OrangeMoney] CALLBACK ignored: could not read it ({}: {})", e.getClass().getSimpleName(), e.getMessage());
        }
        return ResponseEntity.ok(Map.of("received", true));
    }

    private static String find(JsonNode n, String field) {
        if (n == null) return null;
        if (n.has(field) && n.get(field).isTextual()) return n.get(field).asText();
        for (JsonNode child : n) {
            String v = find(child, field);
            if (v != null) return v;
        }
        return null;
    }
}
