package com.bt.fretchain.primary.controller.admin;

import com.bt.fretchain.bean.DataTableResponsePacket;
import com.bt.fretchain.bean.KeyValueDto;
import com.bt.fretchain.bean.ResponseData;
import com.bt.fretchain.primary.controller._BaseController;
import com.bt.fretchain.primary.dto.VehicleDTO;
import com.bt.fretchain.primary.pojo.SystemUser;
import com.bt.fretchain.primary.service.VehicleService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/admin/api/vehicle")
@RequiredArgsConstructor
public class VehicleController extends _BaseController {

    private final VehicleService vehicleService;

    @PostMapping("/save")
    public ResponseEntity<ResponseData> save(
            @Valid @RequestBody VehicleDTO.SaveOrUpdate request
    ) {
        SystemUser user = getLoggedInUser();

        VehicleDTO.Detail data = vehicleService.save(request, user);

        return ResponseEntity.ok(
                ResponseData.builder()
                        .statusCode(200)
                        .message("record.saved")
                        .data(data)
                        .build()
        );
    }

    @PutMapping("/{uuid}")
    public ResponseEntity<ResponseData> update(
            @PathVariable String uuid,
            @Valid @RequestBody VehicleDTO.SaveOrUpdate request
    ) {
        SystemUser user = getLoggedInUser();

        VehicleDTO.Detail data = vehicleService.update(uuid, request, user);

        return ResponseEntity.ok(
                ResponseData.builder()
                        .statusCode(200)
                        .message("record.updated")
                        .data(data)
                        .build()
        );
    }

    @GetMapping("/{uuid}")
    public ResponseEntity<ResponseData> getById(
            @PathVariable String uuid
    ) {
        VehicleDTO.Detail data = vehicleService.getById(uuid);

        return ResponseEntity.ok(
                ResponseData.builder()
                        .statusCode(200)
                        .message("record.fetched")
                        .data(data)
                        .build()
        );
    }

    @PostMapping("/list")
    public ResponseEntity<ResponseData> list(
            @Valid @RequestBody VehicleDTO.ListOrSearchData request
    ) {
        DataTableResponsePacket<VehicleDTO.Detail> data =
                vehicleService.getListData(request);

        return ResponseEntity.ok(
                ResponseData.builder()
                        .statusCode(200)
                        .message("record.list.fetched")
                        .data(data)
                        .build()
        );
    }

    @PatchMapping("/{uuid}/status")
    public ResponseEntity<ResponseData> updateStatus(
            @PathVariable String uuid,
            @RequestParam Boolean active
    ) {
        SystemUser user = getLoggedInUser();

        vehicleService.updateStatus(uuid, active, user);

        return ResponseEntity.ok(
                ResponseData.builder()
                        .statusCode(200)
                        .message("status.updated")
                        .build()
        );
    }

    /** Approve / reject (reason required) a vehicle, or send it back to pending (needs VEHICLE_STATUS). */
    @PatchMapping("/{uuid}/review")
    public ResponseEntity<ResponseData> review(
            @PathVariable String uuid,
            @jakarta.validation.Valid @RequestBody VehicleDTO.Review req
    ) {
        return ResponseEntity.ok(ResponseData.builder()
                .statusCode(200).message("status.updated")
                .data(vehicleService.review(uuid, req.getStatus(), req.getReason(), getLoggedInUser())).build());
    }

    /** The vehicles a driver form may offer: the chosen fleet owner's, or (no owner) the platform's own; ones already taken are left out. */
    @GetMapping("/assignable")
    public ResponseEntity<ResponseData> assignable(
            @RequestParam(required = false) String vendorUuid,
            @RequestParam(required = false) String currentVehicleUuid
    ) {
        boolean platformOnly = vendorUuid == null || vendorUuid.isBlank();
        return ResponseEntity.ok(ResponseData.builder().statusCode(200).message("record.dropdown.fetched")
                .data(vehicleService.assignable(vendorUuid, platformOnly, currentVehicleUuid)).build());
    }

    @GetMapping("/list-in-key-value")
    public ResponseEntity<ResponseData> listInKeyValue(
            @RequestParam(required = false) String vendorUuid
    ) {

        List<KeyValueDto> data = vehicleService.getKeyValueList(vendorUuid);

        return ResponseEntity.ok(
                ResponseData.builder()
                        .statusCode(200)
                        .message("record.dropdown.fetched")
                        .data(data)
                        .build()
        );
    }
}