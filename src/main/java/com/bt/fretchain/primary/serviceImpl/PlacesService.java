package com.bt.fretchain.primary.serviceImpl;

import com.bt.fretchain.exception.BadRequestException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.Getter;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Address search for every app and screen: type an address, pick a suggestion, get the full address and its coordinates;
 * or drop a pin and get the address. The Google key stays on the server, answers are cached (the same place is asked for
 * again and again), and every caller and the whole day are limited so a bug or a bot cannot run up a bill.
 * Uses Places API (New) and the Geocoding API: both must be enabled for the backend key in Google Cloud.
 */
@Slf4j
@Service
public class PlacesService {

    @Getter
    @Setter
    public static class Suggestion {
        private String placeId;
        private String text;
        private String mainText;
        private String secondaryText;
    }

    @Getter
    @Setter
    public static class Place {
        private String placeId;
        private String name;
        private String address;
        private Double latitude;
        private Double longitude;
        /** neighbourhood / district, when the address has one */
        private String area;
        private String city;
        private String state;
        private String country;
        private String postalCode;
    }

    @Value("${google.maps.api-key:}") private String apiKey;
    @Value("${places.base-url:https://places.googleapis.com}") private String baseUrl;
    @Value("${places.geocode-url:https://maps.googleapis.com/maps/api/geocode/json}") private String geocodeUrl;
    /** Countries to search in, e.g. "cm" (empty = anywhere). */
    @Value("${places.region-codes:}") private String regionCodes;
    @Value("${places.daily-limit:5000}") private int dailyLimit;
    @Value("${places.per-caller-per-minute:40}") private int perMinute;

    private final ObjectMapper mapper = new ObjectMapper();
    private final RestTemplate http = client();
    private final Map<String, Place> cache = new ConcurrentHashMap<>();
    private final Map<String, long[]> callers = new ConcurrentHashMap<>();   // caller -> {minute, count}
    private final AtomicInteger today = new AtomicInteger();
    private volatile LocalDate day = LocalDate.now();

    private static RestTemplate client() {
        SimpleClientHttpRequestFactory f = new SimpleClientHttpRequestFactory();
        f.setConnectTimeout(3000);
        f.setReadTimeout(5000);
        return new RestTemplate(f);
    }

    public boolean configured() {
        return apiKey != null && !apiKey.isBlank();
    }

    // ---------------------------------------------------------------- search

    public List<Suggestion> autocomplete(String caller, String text, Double lat, Double lng, String sessionToken) {
        if (text == null || text.trim().length() < 2) return List.of();
        allow(caller);
        try {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("input", text.trim());
            body.put("languageCode", "en");
            if (sessionToken != null && !sessionToken.isBlank()) body.put("sessionToken", sessionToken);
            if (regionCodes != null && !regionCodes.isBlank()) body.put("includedRegionCodes", List.of(regionCodes.split("\\s*,\\s*")));
            if (lat != null && lng != null) {
                body.put("locationBias", Map.of("circle", Map.of("center", Map.of("latitude", lat, "longitude", lng), "radius", 50000.0)));
            }
            HttpHeaders h = headers("suggestions.placePrediction.placeId,suggestions.placePrediction.text,suggestions.placePrediction.structuredFormat");
            JsonNode root = mapper.readTree(http.exchange(baseUrl + "/v1/places:autocomplete", HttpMethod.POST, new HttpEntity<>(body, h), String.class).getBody());
            List<Suggestion> out = new ArrayList<>();
            for (JsonNode s : root.path("suggestions")) {
                JsonNode p = s.path("placePrediction");
                if (p.isMissingNode()) continue;
                Suggestion x = new Suggestion();
                x.setPlaceId(p.path("placeId").asText(null));
                x.setText(p.path("text").path("text").asText(null));
                x.setMainText(p.path("structuredFormat").path("mainText").path("text").asText(x.getText()));
                x.setSecondaryText(p.path("structuredFormat").path("secondaryText").path("text").asText(null));
                if (x.getPlaceId() != null) out.add(x);
            }
            return out;
        } catch (BadRequestException e) {
            throw e;
        } catch (Exception e) {
            return fail("autocomplete", e);
        }
    }

    /** The chosen suggestion: full address and coordinates. */
    public Place details(String caller, String placeId, String sessionToken) {
        if (placeId == null || placeId.isBlank()) throw new BadRequestException("places.invalid");
        Place hit = cache.get("p:" + placeId);
        if (hit != null) return hit;
        allow(caller);
        try {
            HttpHeaders h = headers("id,displayName,formattedAddress,location,addressComponents");
            String url = baseUrl + "/v1/places/" + placeId + (sessionToken == null || sessionToken.isBlank() ? "" : "?sessionToken=" + sessionToken);
            JsonNode n = mapper.readTree(http.exchange(url, HttpMethod.GET, new HttpEntity<>(h), String.class).getBody());
            Place p = new Place();
            p.setPlaceId(n.path("id").asText(placeId));
            p.setName(n.path("displayName").path("text").asText(null));
            p.setAddress(n.path("formattedAddress").asText(null));
            p.setLatitude(n.path("location").path("latitude").asDouble());
            p.setLongitude(n.path("location").path("longitude").asDouble());
            for (JsonNode c : n.path("addressComponents")) {
                String name = c.path("longText").asText(null);
                for (JsonNode t : c.path("types")) fill(p, t.asText(), name);
            }
            remember("p:" + placeId, p);
            return p;
        } catch (BadRequestException e) {
            throw e;
        } catch (Exception e) {
            fail("details", e);
            throw new BadRequestException("places.unavailable");
        }
    }

    /** A pin dropped on the map: the address there. */
    public Place reverse(String caller, double lat, double lng) {
        String key = "r:" + Math.round(lat * 10000) + "," + Math.round(lng * 10000);   // about 11 m: the same spot is asked once
        Place hit = cache.get(key);
        if (hit != null) return hit;
        allow(caller);
        try {
            JsonNode n = mapper.readTree(http.getForObject(geocodeUrl + "?latlng=" + lat + "," + lng + "&language=en&key=" + apiKey, String.class));
            String status = n.path("status").asText("");
            if ("ZERO_RESULTS".equals(status)) return null;
            if (!"OK".equals(status)) {
                log.warn("Geocoding refused: {} {}", status, n.path("error_message").asText(""));
                throw new BadRequestException("places.unavailable");
            }
            JsonNode r = n.path("results").path(0);
            Place p = new Place();
            p.setAddress(r.path("formatted_address").asText(null));
            p.setLatitude(lat);
            p.setLongitude(lng);
            p.setPlaceId(r.path("place_id").asText(null));
            for (JsonNode c : r.path("address_components")) {
                String name = c.path("long_name").asText(null);
                for (JsonNode t : c.path("types")) fill(p, t.asText(), name);
            }
            remember(key, p);
            return p;
        } catch (BadRequestException e) {
            throw e;
        } catch (Exception e) {
            fail("reverse geocoding", e);
            throw new BadRequestException("places.unavailable");
        }
    }

    // ---------------------------------------------------------------- helpers

    private HttpHeaders headers(String fieldMask) {
        if (!configured()) throw new BadRequestException("places.unavailable");
        HttpHeaders h = new HttpHeaders();
        h.setContentType(MediaType.APPLICATION_JSON);
        h.set("X-Goog-Api-Key", apiKey);
        h.set("X-Goog-FieldMask", fieldMask);
        return h;
    }

    private static void fill(Place p, String type, String name) {
        switch (type) {
            case "locality" -> p.setCity(name);
            case "sublocality", "sublocality_level_1", "neighborhood" -> { if (p.getArea() == null) p.setArea(name); }
            case "administrative_area_level_2" -> { if (p.getCity() == null) p.setCity(name); }
            case "administrative_area_level_1" -> p.setState(name);
            case "country" -> p.setCountry(name);
            case "postal_code" -> p.setPostalCode(name);
            default -> { }
        }
    }

    private void remember(String key, Place p) {
        if (cache.size() > 5000) cache.clear();   // simple: start again rather than grow without end
        cache.put(key, p);
    }

    private List<Suggestion> fail(String what, Exception e) {
        // never include the key; Google's own message says what is wrong (API not enabled, key restricted...)
        String msg = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage().replaceAll("key=[^&\\s\"]+", "key=…");
        log.warn("Places {} failed: {}", what, msg);
        throw new BadRequestException("places.unavailable");
    }

    /** One caller (an IP address) and the whole day are limited: a bug or a bot cannot run up a bill. */
    private void allow(String caller) {
        LocalDate now = LocalDate.now();
        if (!now.equals(day)) {
            synchronized (this) {
                if (!now.equals(day)) { day = now; today.set(0); }
            }
        }
        if (today.incrementAndGet() > dailyLimit) throw new BadRequestException("places.limit");
        long minute = System.currentTimeMillis() / 60000;
        long[] c = callers.compute(caller == null ? "?" : caller, (k, v) -> v == null || v[0] != minute ? new long[]{minute, 1} : new long[]{minute, v[1] + 1});
        if (c[1] > perMinute) throw new BadRequestException("places.limit");
        if (callers.size() > 20000) callers.clear();
    }
}
