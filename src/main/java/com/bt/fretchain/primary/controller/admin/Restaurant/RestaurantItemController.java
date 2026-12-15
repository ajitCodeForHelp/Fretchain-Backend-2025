package com.bt.fretchain.primary.controller.admin.Restaurant;

import com.bt.fretchain.bean.DataTableResponsePacket;
import com.bt.fretchain.bean.ResponseData;
import com.bt.fretchain.primary.controller._BaseController;
import com.bt.fretchain.primary.dto.RestaurantItemDTO;
import com.bt.fretchain.primary.service.RestaurantItemService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import com.bt.fretchain.primary.importer.StoreItemImportService;

@RestController
@RequestMapping("/admin/api/restaurant-item")
@RequiredArgsConstructor
public class RestaurantItemController extends _BaseController {

    private final StoreItemImportService importer;
    private final RestaurantItemService service;

    @PostMapping("/save")
    public ResponseEntity<ResponseData> save(
            @Valid @RequestBody RestaurantItemDTO.SaveOrUpdate request) {

        return ResponseEntity.ok(ResponseData.builder()
                .statusCode(200)
                .message("record.saved")
                .data(service.save(request, getLoggedInUser()))
                .build());
    }

    @PutMapping("/{uuid}")
    public ResponseEntity<ResponseData> update(
            @PathVariable String uuid,
            @Valid @RequestBody RestaurantItemDTO.SaveOrUpdate request) {

        return ResponseEntity.ok(ResponseData.builder()
                .statusCode(200)
                .message("record.updated")
                .data(service.update(uuid, request, getLoggedInUser()))
                .build());
    }

    @GetMapping("/{uuid}")
    public ResponseEntity<ResponseData> getById(
            @PathVariable String uuid) {

        return ResponseEntity.ok(ResponseData.builder()
                .statusCode(200)
                .message("record.fetched")
                .data(service.getById(uuid))
                .build());
    }

    @PostMapping("/list")
    public ResponseEntity<ResponseData> list(
            @Valid @RequestBody RestaurantItemDTO.ListOrSearchData request) {

        DataTableResponsePacket<RestaurantItemDTO.Detail> data =
                service.getListData(request);

        return ResponseEntity.ok(ResponseData.builder()
                .statusCode(200)
                .message("record.list.fetched")
                .data(data)
                .build());
    }

    @PatchMapping("/{uuid}/status")
    public ResponseEntity<ResponseData> updateStatus(
            @PathVariable String uuid,
            @RequestParam Boolean active) {

        service.updateStatus(uuid, active, getLoggedInUser());

        return ResponseEntity.ok(ResponseData.builder()
                .statusCode(200)
                .message("status.updated")
                .build());
    }

    /** The Excel file to fill in: one row per dish. */
    @GetMapping("/import-template")
    public ResponseEntity<byte[]> importTemplate() {
        byte[] bytes = importer.template(true);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"dishes-template.xlsx\"")
                .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .body(bytes);
    }

    /** Upload the filled Excel file: dishs are created, rows that cannot be saved are listed with the reason. */
    @PostMapping(value = "/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ResponseData> importItems(@RequestParam String restaurantUuid, @RequestPart("file") MultipartFile file) {
        return ResponseEntity.ok(ResponseData.builder().statusCode(200).message("record.saved")
                .data(importer.importItems(true, restaurantUuid, file, getLoggedInUser())).build());
    }
}
