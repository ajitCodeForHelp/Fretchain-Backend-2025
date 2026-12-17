package com.bt.fretchain.primary.controller.publicapi;

import com.bt.fretchain.bean.ResponseData;
import com.bt.fretchain.primary.serviceImpl.PublicSiteService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Public (no login): the vehicles Fretchain offers, for the website's Fleet section. */
@RestController
@RequestMapping("/public/api/fleet")
@RequiredArgsConstructor
public class PublicFleetController {

    private final PublicSiteService service;

    @GetMapping
    public ResponseEntity<ResponseData> fleet() {
        return ResponseEntity.ok(ResponseData.builder().statusCode(200).message("record.fetched").data(service.fleet()).build());
    }
}
