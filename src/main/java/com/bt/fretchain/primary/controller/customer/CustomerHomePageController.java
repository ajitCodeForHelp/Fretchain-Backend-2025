package com.bt.fretchain.primary.controller.customer;

import com.bt.fretchain.bean.ResponseData;
import com.bt.fretchain.primary.dto.CustomerHomePageDTO;
import com.bt.fretchain.primary.service.CustomerHomePageService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/customer/api/home")
@RequiredArgsConstructor
public class CustomerHomePageController {

    private final CustomerHomePageService customerHomePageService;
    private final com.bt.fretchain.primary.service.SettingsService settingsService;

    /** Support contacts and legal links, all edited by the admin in Settings (no login needed: guests can read them too). */
    @GetMapping("/contact")
    public ResponseEntity<ResponseData> contact() {
        var p = settingsService.getPlatform();
        java.util.Map<String, Object> m = new java.util.LinkedHashMap<>();
        m.put("supportEmail", p.getSupportEmail() == null || p.getSupportEmail().isBlank() ? "info@fretchain.co" : p.getSupportEmail());
        m.put("supportPhone", p.getSupportPhone());
        m.put("supportWhatsapp", p.getSupportWhatsapp());
        m.put("privacyPolicyUrl", p.getPrivacyPolicyUrl());
        m.put("termsConditionUrl", p.getTermsConditionUrl());
        return ResponseEntity.ok(ResponseData.builder().statusCode(200).message("record.fetched").data(m).build());
    }

    @GetMapping("/banners")
    public ResponseEntity<ResponseData> getBanners() {

        return ResponseEntity.ok(
                ResponseData.builder()
                        .statusCode(200)
                        .message("record.fetched")
                        .data(customerHomePageService.getBannerList())
                        .build()
        );
    }

    @GetMapping("/categories")
    public ResponseEntity<ResponseData> getCategories() {
        return ResponseEntity.ok(
                ResponseData.builder()
                        .statusCode(200)
                        .message("record.fetched")
                        .data(customerHomePageService.getCategoryList())
                        .build()
        );
    }

    @PostMapping("/vehicle-categories")
    public ResponseEntity<ResponseData> getVehicleCategories(
            @RequestBody CustomerHomePageDTO.VehicleCategoryFareRequest request
    ) {
        return ResponseEntity.ok(
                ResponseData.builder()
                        .statusCode(200)
                        .message("record.fetched")
                        .data(
                                customerHomePageService.getVehicleCategoryList(
                                        request
                                )
                        )
                        .build()
        );
    }


    @PostMapping("/check-service")
    public ResponseEntity<ResponseData> checkService(
            @Valid @RequestBody CustomerHomePageDTO.CheckServiceRequest request
    ) {

        return ResponseEntity.ok(
                ResponseData.builder()
                        .statusCode(200)
                        .message("service.checked")
                        .data(customerHomePageService.checkService(request))
                        .build()
        );
    }
}