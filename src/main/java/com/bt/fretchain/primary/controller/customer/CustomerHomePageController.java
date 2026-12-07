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
    private final com.bt.fretchain.primary.serviceImpl.PlatformInfoService platformInfo;

    /** The company details the admin keeps in Settings → Platform (public: guests and the login screen read them too). */
    @GetMapping({"/platform", "/contact"})
    public ResponseEntity<ResponseData> platform() {
        return ResponseEntity.ok(ResponseData.builder().statusCode(200).message("record.fetched").data(platformInfo.publicView()).build());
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