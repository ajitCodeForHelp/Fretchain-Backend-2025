package com.bt.fretchain.primary.serviceImpl;

import com.bt.fretchain.primary.dto.CustomerHomePageDTO;
import com.bt.fretchain.primary.dto.DistanceTimeDTO;
import com.bt.fretchain.primary.pojo.ServiceRadius;
import com.bt.fretchain.primary.repository.ServiceRadiusRepository;
import com.bt.fretchain.primary.service.DistanceCalculationService;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class DistanceCalculationServiceImpl
        implements DistanceCalculationService {

    private final ServiceRadiusRepository serviceRadiusRepository;

    private final RestTemplate restTemplate;

    @Value("${google.maps.api-key:}")
    private String googleApiKey;

    @Value("${routes.base-url:https://routes.googleapis.com}")
    private String routesBaseUrl;

    @Value("${distance.provider:HAVERSINE}")
    private String distanceProvider;

    @Override
    public boolean isLocationInsideServiceRadius(
            Double latitude,
            Double longitude
    ) {

        // one read per request, however many addresses are checked
        List<ServiceRadius> radiusList = com.bt.fretchain.configuration.RequestMemo.get("serviceRadius",
                () -> serviceRadiusRepository.findByActiveTrueAndDeletedFalse());

        for (ServiceRadius radius : radiusList) {

            double distanceInMeter =
                    calculateDistanceInMeter(
                            latitude,
                            longitude,
                            radius.getCenterLatitude(),
                            radius.getCenterLongitude()
                    );

            if (distanceInMeter <= radius.getRadiusInMeter()) {
                return true;
            }
        }

        return false;
    }

    @Override
    public DistanceTimeDTO calculateMultiDropDistance(
            Double pickupLat,
            Double pickupLng,
            List<CustomerHomePageDTO.DropLocationRequest> dropLocations
    ) {

        double totalDistanceKm = 0.0;
        int totalTimeMinutes = 0;

        double startLat = pickupLat;
        double startLng = pickupLng;

        for (CustomerHomePageDTO.DropLocationRequest drop : dropLocations) {

            DistanceTimeDTO segmentDistance;

            try {

                if ("GOOGLE".equalsIgnoreCase(distanceProvider)) {
                    segmentDistance =
                            calculateByGoogle(
                                    startLat,
                                    startLng,
                                    drop.getLatitude(),
                                    drop.getLongitude()
                            );
                } else {
                    segmentDistance =
                            calculateByHaversine(
                                    startLat,
                                    startLng,
                                    drop.getLatitude(),
                                    drop.getLongitude()
                            );
                }

            } catch (Exception ex) {

                segmentDistance =
                        calculateByHaversine(
                                startLat,
                                startLng,
                                drop.getLatitude(),
                                drop.getLongitude()
                        );
            }

            totalDistanceKm += segmentDistance.getDistanceKm();
            totalTimeMinutes += segmentDistance.getEstimatedTimeMinutes();

            startLat = drop.getLatitude();
            startLng = drop.getLongitude();
        }

        DistanceTimeDTO total = new DistanceTimeDTO();
        total.setDistanceKm(
                Math.round(totalDistanceKm * 100.0) / 100.0
        );
        total.setEstimatedTimeMinutes(totalTimeMinutes);

        return total;
    }

    @Override
    public DistanceTimeDTO calculateByHaversine(
            Double pickupLat,
            Double pickupLng,
            Double dropLat,
            Double dropLng
    ) {

        double distanceKm =
                calculateDistanceInMeter(
                        pickupLat,
                        pickupLng,
                        dropLat,
                        dropLng
                ) / 1000.0;

        DistanceTimeDTO dto = new DistanceTimeDTO();
        dto.setDistanceKm(
                Math.round(distanceKm * 100.0) / 100.0
        );

        dto.setEstimatedTimeMinutes(
                (int) Math.ceil((distanceKm / 35.0) * 60)
        );

        return dto;
    }

    /**
     * Road distance and time from Google's Routes API (the current product; the old Distance Matrix API is "legacy").
     * Asks for the cheapest kind of answer (no live traffic). Any failure makes the caller use the straight-line distance.
     */
    @Override
    public DistanceTimeDTO calculateByGoogle(
            Double pickupLat,
            Double pickupLng,
            Double dropLat,
            Double dropLng
    ) {

        Map<String, Object> body = Map.of(
                "origin", Map.of("location", Map.of("latLng", Map.of("latitude", pickupLat, "longitude", pickupLng))),
                "destination", Map.of("location", Map.of("latLng", Map.of("latitude", dropLat, "longitude", dropLng))),
                "travelMode", "DRIVE",
                "routingPreference", "TRAFFIC_UNAWARE",
                "units", "METRIC"
        );
        org.springframework.http.HttpHeaders headers = new org.springframework.http.HttpHeaders();
        headers.setContentType(org.springframework.http.MediaType.APPLICATION_JSON);
        headers.set("X-Goog-Api-Key", googleApiKey);
        headers.set("X-Goog-FieldMask", "routes.distanceMeters,routes.duration");

        Map response = restTemplate.postForObject(routesBaseUrl + "/directions/v2:computeRoutes", new org.springframework.http.HttpEntity<>(body, headers), Map.class);

        List routes = response == null ? null : (List) response.get("routes");
        if (routes == null || routes.isEmpty()) {
            throw new RuntimeException("Route not found");
        }
        Map route = (Map) routes.get(0);
        Number distanceMeter = (Number) route.get("distanceMeters");
        // the duration comes as text such as "1234s"
        String durationText = String.valueOf(route.get("duration"));
        double durationSecond = Double.parseDouble(durationText.replace("s", ""));
        if (distanceMeter == null) {
            throw new RuntimeException("Route not found");
        }

        DistanceTimeDTO dto = new DistanceTimeDTO();

        dto.setDistanceKm(
                Math.round(
                        (distanceMeter.doubleValue() / 1000.0) * 100.0
                ) / 100.0
        );

        dto.setEstimatedTimeMinutes(
                (int) Math.ceil(durationSecond / 60.0)
        );

        return dto;
    }

    private double calculateDistanceInMeter(
            double lat1,
            double lon1,
            double lat2,
            double lon2
    ) {

        final int earthRadiusInMeter = 6371000;

        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);

        double a =
                Math.sin(dLat / 2) * Math.sin(dLat / 2)
                        +
                        Math.cos(Math.toRadians(lat1))
                                * Math.cos(Math.toRadians(lat2))
                                * Math.sin(dLon / 2)
                                * Math.sin(dLon / 2);

        double c =
                2 * Math.atan2(
                        Math.sqrt(a),
                        Math.sqrt(1 - a)
                );

        return earthRadiusInMeter * c;
    }
}