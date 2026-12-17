package com.bt.fretchain.primary.controller.publicapi;

import com.bt.fretchain.bean.ResponseData;
import com.bt.fretchain.primary.serviceImpl.PublicSiteService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

/** Public (no login): documents and photos attached to the website's sign-up forms (driver, vendor, shop, restaurant). */
@RestController
@RequestMapping("/public/api/upload")
@RequiredArgsConstructor
public class PublicUploadController {

    private final PublicSiteService service;

    private static String caller(HttpServletRequest r) {
        String f = r.getHeader("X-Forwarded-For");
        return f != null && !f.isBlank() ? f.split(",")[0].trim() : r.getRemoteAddr();
    }

    @PostMapping
    public ResponseEntity<ResponseData> upload(@RequestParam("file") MultipartFile file, HttpServletRequest request) {
        return ResponseEntity.ok(ResponseData.builder().statusCode(200).message("file_uploaded_successfully")
                .data(service.upload(caller(request), file)).build());
    }
}
