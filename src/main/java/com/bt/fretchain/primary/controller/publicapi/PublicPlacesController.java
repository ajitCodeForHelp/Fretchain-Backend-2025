package com.bt.fretchain.primary.controller.publicapi;

import com.bt.fretchain.bean.ResponseData;
import com.bt.fretchain.primary.serviceImpl.PlacesService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/**
 * Address search for the customer app (also before login: the pickup place is chosen first), the admin and partner panels.
 * Limited per caller and per day (see PlacesService), so being open does not make it a way to spend the Google budget.
 */
@RestController
@RequestMapping("/public/api/places")
@RequiredArgsConstructor
public class PublicPlacesController {

    private final PlacesService places;

    private static String caller(HttpServletRequest r) {
        String f = r.getHeader("X-Forwarded-For");
        return f != null && !f.isBlank() ? f.split(",")[0].trim() : r.getRemoteAddr();
    }

    private static ResponseEntity<ResponseData> ok(Object data) {
        return ResponseEntity.ok(ResponseData.builder().statusCode(200).message("record.fetched").data(data).build());
    }

    @GetMapping("/autocomplete")
    public ResponseEntity<ResponseData> autocomplete(@RequestParam String q, @RequestParam(required = false) Double lat, @RequestParam(required = false) Double lng,
                                                     @RequestParam(required = false) String session, HttpServletRequest request) {
        return ok(places.autocomplete(caller(request), q, lat, lng, session));
    }

    @GetMapping("/details")
    public ResponseEntity<ResponseData> details(@RequestParam String placeId, @RequestParam(required = false) String session, HttpServletRequest request) {
        return ok(places.details(caller(request), placeId, session));
    }

    @GetMapping("/reverse")
    public ResponseEntity<ResponseData> reverse(@RequestParam double lat, @RequestParam double lng, HttpServletRequest request) {
        return ok(places.reverse(caller(request), lat, lng));
    }
}
