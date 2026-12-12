package com.bt.fretchain.messaging;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Orange Money Cameroon "merchant payment" API (USSD push / funds call):
 *   1. POST {token-url}                      OAuth2 client_credentials, basic auth (username:password) -> access_token
 *   2. POST {base-url}/mp/init               -> payToken
 *   3. POST {base-url}/mp/pay                -> the customer gets a prompt on the phone and confirms with the PIN
 *   4. POST {base-url}/mp/paymentstatus/{payToken} -> INITIATED | PENDING | SUCCESSFULL | FAILED | CANCELLED | EXPIRED
 * Calls go from the server only (Orange refuses browsers). All credentials come from the environment; nothing here is logged
 * except the HTTP status and a short, secret-free message.
 */
@Slf4j
@Component
public class OrangeMoneyClient {

    /** Thrown when Orange cannot be reached or refuses a call. The message is safe to log, never to show a customer verbatim. */
    public static class OrangeMoneyException extends RuntimeException {
        public OrangeMoneyException(String message) {
            super(message);
        }
    }

    /** What a status check tells. status is Orange's own word (SUCCESSFULL is spelled that way). */
    public record PaymentState(String status, String message, String raw) {
        public boolean successful() {
            return "SUCCESSFULL".equalsIgnoreCase(status) || "SUCCESSFUL".equalsIgnoreCase(status) || "SUCCESS".equalsIgnoreCase(status);
        }
    }

    private final ObjectMapper mapper = new ObjectMapper();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    @Value("${orange.money.enabled:false}") private boolean enabled;
    @Value("${orange.money.token-url:}") private String tokenUrl;
    @Value("${orange.money.base-url:}") private String baseUrl;
    @Value("${orange.money.username:}") private String username;
    @Value("${orange.money.password:}") private String password;
    @Value("${orange.money.channel-msisdn:}") private String channelMsisdn;
    @Value("${orange.money.pin:}") private String pin;
    @Value("${orange.money.x-auth-token:}") private String xAuthToken;
    @Value("${orange.money.notif-url:}") private String notifUrl;
    @Value("${orange.money.timeout-seconds:20}") private int timeoutSeconds;

    private String cachedToken;
    private long tokenValidUntilMs;

    public boolean isConfigured() {
        return enabled && !blank(tokenUrl) && !blank(baseUrl) && !blank(username) && !blank(password)
                && !blank(channelMsisdn) && !blank(pin) && !blank(xAuthToken);
    }

    // ---------------------------------------------------------------- the four calls

    /** The base address without a trailing slash (Orange's mail gives it with one: ".../1.0.2/"). */
    private String base() {
        return baseUrl == null ? "" : baseUrl.trim().replaceAll("/+$", "");
    }

    /** Starts a merchant payment and sends the prompt to the payer's phone. Returns the payToken. */
    public String requestPayment(String orderId, String subscriberMsisdn, long amount, String description) {
        String payToken = text(dataOf(post(base() + "/mp/init", null)), "payToken");
        if (blank(payToken)) {
            throw new OrangeMoneyException("Orange Money did not return a payToken");
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("orderId", orderId);
        body.put("channelUserMsisdn", channelMsisdn);
        body.put("amount", String.valueOf(amount));
        body.put("description", description);
        body.put("pin", pin);
        body.put("subscriberMsisdn", subscriberMsisdn);
        body.put("notifUrl", notifUrl);
        body.put("payToken", payToken);
        post(base() + "/mp/pay", body);
        return payToken;
    }

    /** The state of a payment, straight from Orange (the only thing a credit may rely on). */
    public PaymentState status(String payToken) {
        JsonNode root = post(base() + "/mp/paymentstatus/" + URLEncoder.encode(payToken, StandardCharsets.UTF_8), null);
        JsonNode d = dataOf(root);
        String status = text(d, "status");
        String message = firstNonBlank(text(d, "txnmessage"), text(d, "confirmtxnmessage"), text(root, "message"));
        if ("null".equalsIgnoreCase(message)) message = null;
        return new PaymentState(status == null ? "UNKNOWN" : status.trim().toUpperCase(), message, null);
    }

    // ---------------------------------------------------------------- plumbing

    private synchronized String token() {
        if (cachedToken != null && System.currentTimeMillis() < tokenValidUntilMs) {
            return cachedToken;
        }
        try {
            String basic = Base64.getEncoder().encodeToString((username + ":" + password).getBytes(StandardCharsets.UTF_8));
            HttpRequest req = HttpRequest.newBuilder(URI.create(tokenUrl))
                    .timeout(Duration.ofSeconds(timeoutSeconds))
                    .header("Authorization", "Basic " + basic)
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofString("grant_type=client_credentials"))
                    .build();
            HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() / 100 != 2) {
                throw new OrangeMoneyException("Orange Money token request refused (HTTP " + res.statusCode() + ")");
            }
            JsonNode root = mapper.readTree(res.body());
            JsonNode t = root.has("access_token") ? root : root.path("succès");
            String access = text(t, "access_token");
            if (blank(access)) throw new OrangeMoneyException("Orange Money returned no access token");
            long ttl = t.path("expires_in").asLong(3600);
            cachedToken = access;
            tokenValidUntilMs = System.currentTimeMillis() + Math.max(30, ttl - 60) * 1000L;   // renew a minute early
            return cachedToken;
        } catch (OrangeMoneyException e) {
            throw e;
        } catch (Exception e) {
            // the reason (for example "PKIX path building failed" = the server does not trust Orange's certificate) helps the
            // operator and holds no secret: it goes to the log, never to the customer
            log.warn("Orange Money token request failed: {}: {}", e.getClass().getSimpleName(), e.getMessage());
            Throwable root = e.getCause();
            if (root != null) log.warn("  caused by {}: {}", root.getClass().getSimpleName(), root.getMessage());
            throw new OrangeMoneyException("Orange Money token request failed: " + e.getClass().getSimpleName());
        }
    }

    private JsonNode post(String url, Map<String, Object> body) {
        for (int attempt = 0; attempt < 2; attempt++) {
            try {
                HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(timeoutSeconds))
                        .header("Authorization", "Bearer " + token())
                        .header("X-AUTH-TOKEN", xAuthToken);
                if (body != null) {
                    b.header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(body)));
                } else {
                    b.POST(HttpRequest.BodyPublishers.noBody());
                }
                HttpResponse<String> res = http.send(b.build(), HttpResponse.BodyHandlers.ofString());
                if (res.statusCode() == 401 && attempt == 0) {
                    synchronized (this) { cachedToken = null; }     // the token was refused: get a new one once
                    continue;
                }
                if (res.statusCode() / 100 != 2) {
                    log.warn("Orange Money {} answered HTTP {}", url.replaceAll("^https?://[^/]+", ""), res.statusCode());
                    throw new OrangeMoneyException("Orange Money refused the request (HTTP " + res.statusCode() + ")");
                }
                return res.body() == null || res.body().isBlank() ? mapper.createObjectNode() : mapper.readTree(res.body());
            } catch (OrangeMoneyException e) {
                throw e;
            } catch (Exception e) {
                throw new OrangeMoneyException("Orange Money is not reachable: " + e.getClass().getSimpleName());
            }
        }
        throw new OrangeMoneyException("Orange Money refused the access token");
    }

    /** The documentation wraps answers as {"succès":{"data":{...}}}; a live answer may be {"data":{...}}. Both are read. */
    private static JsonNode dataOf(JsonNode root) {
        if (root.has("data")) return root.get("data");
        if (root.path("succès").has("data")) return root.path("succès").get("data");
        if (root.path("success").has("data")) return root.path("success").get("data");
        return root;
    }

    private static String text(JsonNode n, String field) {
        JsonNode v = n == null ? null : n.get(field);
        return v == null || v.isNull() ? null : v.asText();
    }

    private static String firstNonBlank(String... v) {
        for (String s : v) if (!blank(s)) return s;
        return null;
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }
}
