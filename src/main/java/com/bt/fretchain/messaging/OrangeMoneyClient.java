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
import java.util.regex.Pattern;
import jakarta.annotation.PostConstruct;

/**
 * Orange Money Cameroon "merchant payment" API (USSD push / funds call):
 *   1. POST {token-url}                      OAuth2 client_credentials, basic auth (username:password) -> access_token
 *   2. POST {base-url}/mp/init               -> payToken
 *   3. POST {base-url}/mp/pay                -> the customer gets a prompt on the phone and confirms with the PIN
 *   4. GET  {base-url}/mp/paymentstatus/{payToken} (a POST gets 405) -> INITIATED | PENDING | SUCCESSFULL | FAILED | CANCELLED | EXPIRED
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

        public OrangeMoneyException(String message, Throwable cause) {
            super(message, cause);
        }

        private String providerCode;

        /** Orange's own code when it refused the request, for example "99051" (beneficiary not found); null otherwise. */
        public String getProviderCode() {
            return providerCode;
        }

        OrangeMoneyException withProviderCode(String code) {
            this.providerCode = code;
            return this;
        }

        private int httpStatus;

        /** The HTTP status Orange answered with, or 0 when there was no answer. */
        public int getHttpStatus() {
            return httpStatus;
        }

        OrangeMoneyException withHttpStatus(int status) {
            this.httpStatus = status;
            return this;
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
    /** true = print Orange's replies exactly as received (all headers, whole body, phone numbers in full). Only secrets stay hidden. For finding problems. */
    @Value("${orange.money.log-raw:false}") private boolean logRaw;

    private String cachedToken;
    private long tokenValidUntilMs;

    // ---------------------------------------------------------------- logging (everything an operator needs, nothing secret)

    private static final String TAG = "[OrangeMoney] ";
    /** Values of these JSON keys are replaced by *** in every log line. */
    private static final Pattern SECRET_JSON = Pattern.compile(
            "(\"(?:pin|password|access_token|refresh_token|token|x-auth-token|authorization|client_secret|secret)\"\\s*:\\s*\")([^\"]*)(\")", Pattern.CASE_INSENSITIVE);

    /** What to print for a reply body: normally redacted and cut; in raw mode complete (only secret values hidden). */
    private String shown(String body) {
        if (!logRaw) return redact(body);
        return body == null ? "null" : SECRET_JSON.matcher(body).replaceAll("$1***$3");
    }

    /** All reply headers in raw mode, otherwise only Orange's trace id. */
    private String headersOf(HttpResponse<?> res) {
        if (!logRaw) return "traceId=" + res.headers().firstValue("x-wso2-traceid").orElse("-");
        return "headers=" + res.headers().map();
    }

    /** Phone numbers inside a body are shortened to their last 4 digits. */
    private static final Pattern PHONE_JSON = Pattern.compile("(\"(?:subscriberMsisdn|channelUserMsisdn|msisdn)\"\\s*:\\s*\")(\\d*?)(\\d{4})(\")", Pattern.CASE_INSENSITIVE);

    /** A body for the log: secrets hidden, phone numbers shortened, cut after 2000 characters. */
    static String redact(String body) {
        if (body == null) return "null";
        String r = SECRET_JSON.matcher(body).replaceAll("$1***$3");
        r = PHONE_JSON.matcher(r).replaceAll("$1****$3$4");
        return r.length() > 2000 ? r.substring(0, 2000) + "...(" + r.length() + " chars)" : r;
    }

    /** A phone number for the log: only the last 4 digits. */
    static String phone(String m) {
        if (m == null) return "null";
        return m.length() <= 4 ? "****" : "*".repeat(m.length() - 4) + m.substring(m.length() - 4);
    }

    private static String set(String v) {
        return blank(v) ? "NOT SET" : "set (" + v.trim().length() + " characters)";
    }

    @PostConstruct
    void logConfiguration() {
        StringBuilder missing = new StringBuilder();
        if (!enabled) missing.append(" ORANGE_MONEY_ENABLED=false");
        if (blank(tokenUrl)) missing.append(" token-url");
        if (blank(baseUrl)) missing.append(" base-url");
        if (blank(username)) missing.append(" username");
        if (blank(password)) missing.append(" password");
        if (blank(channelMsisdn)) missing.append(" channel-msisdn");
        if (blank(pin)) missing.append(" pin");
        if (blank(xAuthToken)) missing.append(" x-auth-token");
        if (logRaw) log.warn("{}RAW LOGGING IS ON (orange.money.log-raw=true): Orange's replies are printed completely, with phone numbers. Switch it off when you are done.", TAG);
        log.info("{}configuration: enabled={} tokenUrl={} baseUrl={} notifUrl={} timeout={}s username={} password={} channelMsisdn={} pin={} xAuthToken={}",
                TAG, enabled, tokenUrl, base(), blank(notifUrl) ? "(empty: Orange will not call back, we poll)" : notifUrl, timeoutSeconds,
                set(username), set(password), phone(channelMsisdn), set(pin), set(xAuthToken));
        if (missing.length() > 0) log.warn("{}NOT ready to take payments. Missing / off:{}", TAG, missing);
        else log.info("{}ready to take payments", TAG);
    }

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
        long t0 = System.currentTimeMillis();
        log.info("{}PAYMENT START orderId={} amount={} subscriber={}", TAG, orderId, amount, phone(subscriberMsisdn));
        log.info("{}step 1/2 init: asking Orange for a payToken", TAG);
        String payToken = text(dataOf(post("init", base() + "/mp/init", null)), "payToken");
        if (blank(payToken)) {
            log.error("{}step 1/2 init FAILED: Orange did not return a payToken (orderId={})", TAG, orderId);
            throw new OrangeMoneyException("Orange Money did not return a payToken");
        }
        log.info("{}step 1/2 init OK: payToken={}", TAG, payToken);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("orderId", orderId);
        body.put("channelUserMsisdn", channelMsisdn);
        body.put("amount", String.valueOf(amount));
        body.put("description", description);
        body.put("pin", pin);
        body.put("subscriberMsisdn", subscriberMsisdn);
        body.put("notifUrl", notifUrl);
        body.put("payToken", payToken);
        log.info("{}step 2/2 pay: sending the prompt to {} (channel {}, notifUrl {})", TAG, phone(subscriberMsisdn), phone(channelMsisdn),
                blank(notifUrl) ? "(empty)" : notifUrl);
        post("pay", base() + "/mp/pay", body);
        log.info("{}PAYMENT REQUEST ACCEPTED payToken={} orderId={} in {} ms: the customer now has the prompt on the phone", TAG, payToken, orderId,
                System.currentTimeMillis() - t0);
        return payToken;
    }

    /** The state of a payment, straight from Orange (the only thing a credit may rely on). */
    public PaymentState status(String payToken) {
        log.info("{}status check: payToken={}", TAG, payToken);
        String url = base() + "/mp/paymentstatus/" + URLEncoder.encode(payToken, StandardCharsets.UTF_8);
        JsonNode root;
        try {
            root = send("status", "GET", url, null);      // Orange answers 405 to POST on this address: it is a GET
        } catch (OrangeMoneyException e) {
            if (e.getHttpStatus() != 405) throw e;
            log.warn("{}status: GET was refused with 405, trying POST", TAG);
            root = send("status", "POST", url, null);
        }
        JsonNode d = dataOf(root);
        String status = text(d, "status");
        String message = firstNonBlank(text(d, "txnmessage"), text(d, "confirmtxnmessage"), text(root, "message"));
        if ("null".equalsIgnoreCase(message)) message = null;
        log.info("{}status result: payToken={} status={} message={}", TAG, payToken, status == null ? "UNKNOWN" : status.trim().toUpperCase(), message);
        return new PaymentState(status == null ? "UNKNOWN" : status.trim().toUpperCase(), message, null);
    }

    // ---------------------------------------------------------------- plumbing

    private synchronized String token() {
        if (cachedToken != null && System.currentTimeMillis() < tokenValidUntilMs) {
            log.info("{}token: using the saved access token (valid for {} more seconds)", TAG, (tokenValidUntilMs - System.currentTimeMillis()) / 1000);
            return cachedToken;
        }
        long t0 = System.currentTimeMillis();
        log.info("{}token: asking for a new access token at {}", TAG, tokenUrl);
        try {
            String basic = Base64.getEncoder().encodeToString((username + ":" + password).getBytes(StandardCharsets.UTF_8));
            HttpRequest req = HttpRequest.newBuilder(URI.create(tokenUrl))
                    .timeout(Duration.ofSeconds(timeoutSeconds))
                    .header("Authorization", "Basic " + basic)
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofString("grant_type=client_credentials"))
                    .build();
            log.info("{}token: -> POST {} headers=[Authorization=Basic ***, Content-Type=application/x-www-form-urlencoded] body=grant_type=client_credentials", TAG, tokenUrl);
            HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
            log.info("{}token: <- HTTP {} in {} ms {} body={}", TAG, res.statusCode(), System.currentTimeMillis() - t0, headersOf(res), shown(res.body()));
            if (res.statusCode() / 100 != 2) {
                log.error("{}token: REFUSED by Orange (HTTP {}). Check username / password and the token address.", TAG, res.statusCode());
                throw new OrangeMoneyException("Orange Money token request refused (HTTP " + res.statusCode() + ")");
            }
            JsonNode root = mapper.readTree(res.body());
            JsonNode t = root.has("access_token") ? root : root.path("succès");
            String access = text(t, "access_token");
            if (blank(access)) {
                log.error("{}token: Orange answered OK but with no access_token", TAG);
                throw new OrangeMoneyException("Orange Money returned no access token");
            }
            long ttl = t.path("expires_in").asLong(3600);
            cachedToken = access;
            tokenValidUntilMs = System.currentTimeMillis() + Math.max(30, ttl - 60) * 1000L;   // renew a minute early
            log.info("{}token: OK, new access token saved (Orange says it lives {} s)", TAG, ttl);
            return cachedToken;
        } catch (OrangeMoneyException e) {
            throw e;
        } catch (Exception e) {
            // the reason (for example "PKIX path building failed" = the server does not trust Orange's certificate) helps the
            // operator and holds no secret: it goes to the log, never to the customer
            log.error("{}token: request FAILED after {} ms: {}: {}", TAG, System.currentTimeMillis() - t0, e.getClass().getName(), e.getMessage(), e);
            for (Throwable c = e.getCause(); c != null; c = c.getCause()) {
                log.error("{}token:   caused by {}: {}", TAG, c.getClass().getName(), c.getMessage());
            }
            throw new OrangeMoneyException("Orange Money token request failed: " + e.getClass().getSimpleName(), e);
        }
    }

    private JsonNode post(String step, String url, Map<String, Object> body) {
        return send(step, "POST", url, body);
    }

    /** One call to Orange with the given HTTP method. Retries once with a new token when Orange refuses the old one. */
    private JsonNode send(String step, String method, String url, Map<String, Object> body) {
        for (int attempt = 0; attempt < 2; attempt++) {
            long t0 = System.currentTimeMillis();
            try {
                HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(timeoutSeconds))
                        .header("Authorization", "Bearer " + token())
                        .header("X-AUTH-TOKEN", xAuthToken);
                String json = null;
                if ("GET".equals(method)) {
                    b.GET();
                } else if (body != null) {
                    json = mapper.writeValueAsString(body);
                    b.header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(json));
                } else {
                    b.POST(HttpRequest.BodyPublishers.noBody());
                }
                log.info("{}{}: -> {} {} (attempt {}/2) headers=[Authorization=Bearer ***, X-AUTH-TOKEN=***{}] body={}", TAG, step, method, url, attempt + 1,
                        body != null ? ", Content-Type=application/json" : "", json == null ? "(none)" : redact(json));
                HttpResponse<String> res = http.send(b.build(), HttpResponse.BodyHandlers.ofString());
                log.info("{}{}: <- HTTP {} in {} ms {} body={}", TAG, step, res.statusCode(), System.currentTimeMillis() - t0, headersOf(res), shown(res.body()));
                if (res.statusCode() == 401 && attempt == 0) {
                    log.warn("{}{}: Orange refused the access token (401): getting a new one and trying once more", TAG, step);
                    synchronized (this) { cachedToken = null; }     // the token was refused: get a new one once
                    continue;
                }
                if (res.statusCode() / 100 != 2) {
                    log.error("{}{}: REFUSED by Orange: HTTP {} on {} body={}", TAG, step, res.statusCode(), url.replaceAll("^https?://[^/]+", ""), shown(res.body()));
                    throw new OrangeMoneyException("Orange Money refused the request (HTTP " + res.statusCode() + ")").withProviderCode(providerCodeOf(res.body())).withHttpStatus(res.statusCode());
                }
                return res.body() == null || res.body().isBlank() ? mapper.createObjectNode() : mapper.readTree(res.body());
            } catch (OrangeMoneyException e) {
                throw e;
            } catch (Exception e) {
                log.error("{}{}: request FAILED after {} ms: {}: {}", TAG, step, System.currentTimeMillis() - t0, e.getClass().getName(), e.getMessage(), e);
                for (Throwable c = e.getCause(); c != null; c = c.getCause()) {
                    log.error("{}{}:   caused by {}: {}", TAG, step, c.getClass().getName(), c.getMessage());
                }
                throw new OrangeMoneyException("Orange Money is not reachable: " + e.getClass().getSimpleName(), e);
            }
        }
        log.error("{}{}: Orange refused the access token twice", TAG, step);
        throw new OrangeMoneyException("Orange Money refused the access token");
    }

    /** Orange's refusal text starts with its code: {"message":"99051 ::  Beneficiaire introuvable", ...}. Returns "99051", or null. */
    private String providerCodeOf(String body) {
        try {
            JsonNode root = mapper.readTree(body);
            String m = text(root, "message");
            if (m != null && m.matches("^\\s*\\d+\\s*::.*")) return m.substring(0, m.indexOf(':')).trim();
            String c = text(dataOf(root), "inittxnstatus");
            return blank(c) ? null : c.trim();
        } catch (Exception e) {
            return null;
        }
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
