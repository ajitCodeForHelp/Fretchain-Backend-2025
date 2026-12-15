package com.bt.fretchain.primary.controller.partner.restaurant;

import com.bt.fretchain.bean.ResponseData;
import com.bt.fretchain.primary.controller._BaseController;
import com.bt.fretchain.primary.dto.RestaurantItemDTO;
import com.bt.fretchain.primary.pojo.RestaurantStaff;
import com.bt.fretchain.primary.pojo.SystemUser;
import com.bt.fretchain.primary.pojo.enums.RestaurantActivity;
import com.bt.fretchain.primary.service.RestaurantItemService;
import com.bt.fretchain.primary.serviceImpl.RestaurantAccessService;
import com.bt.fretchain.primary.controller.partner.PartnerRequestValidator;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import com.bt.fretchain.primary.importer.StoreItemImportService;

/** Restaurant login: own items. The restaurant always comes from the logged-in user. */
@RestController
@RequestMapping("/partner/api/restaurant-item")
@RequiredArgsConstructor
public class PartnerRestaurantItemController extends _BaseController {

    private final StoreItemImportService importer;
    private final RestaurantItemService service;
    private final RestaurantAccessService access;
    private final PartnerRequestValidator validator;

    @PostMapping("/save")
    @Transactional
    public ResponseEntity<ResponseData> save(@RequestBody RestaurantItemDTO.SaveOrUpdate request) {
        SystemUser user = getLoggedInUser();
        RestaurantStaff staff = access.require(user, RestaurantActivity.ITEM_ADD);
        request.setRestaurantUuid(staff.getRestaurant().getUuid());
        return ok(service.save(validator.validate(request), user), "record.saved");
    }

    @PutMapping("/{uuid}")
    @Transactional
    public ResponseEntity<ResponseData> update(@PathVariable String uuid,
                                               @RequestBody RestaurantItemDTO.SaveOrUpdate request) {
        SystemUser user = getLoggedInUser();
        RestaurantStaff staff = access.require(user, RestaurantActivity.ITEM_EDIT);
        access.ensureSameRestaurant(service.getById(uuid).getRestaurantUuid(), staff);
        request.setRestaurantUuid(staff.getRestaurant().getUuid());
        return ok(service.update(uuid, validator.validate(request), user), "record.updated");
    }

    @GetMapping("/{uuid}")
    @Transactional(readOnly = true)
    public ResponseEntity<ResponseData> getById(@PathVariable String uuid) {
        RestaurantStaff staff = access.require(getLoggedInUser(), RestaurantActivity.ITEM_VIEW);
        RestaurantItemDTO.Detail detail = service.getById(uuid);
        access.ensureSameRestaurant(detail.getRestaurantUuid(), staff);
        return ok(detail, "record.fetched");
    }

    @PostMapping("/list")
    @Transactional(readOnly = true)
    public ResponseEntity<ResponseData> list(@RequestBody RestaurantItemDTO.ListOrSearchData request) {
        RestaurantStaff staff = access.require(getLoggedInUser(), RestaurantActivity.ITEM_VIEW);
        request.setRestaurantUuid(staff.getRestaurant().getUuid());
        return ok(service.getListData(request), "record.list.fetched");
    }

    @PatchMapping("/{uuid}/status")
    @Transactional
    public ResponseEntity<ResponseData> updateStatus(@PathVariable String uuid, @RequestParam Boolean active) {
        SystemUser user = getLoggedInUser();
        RestaurantStaff staff = access.require(user, RestaurantActivity.ITEM_STATUS);
        access.ensureSameRestaurant(service.getById(uuid).getRestaurantUuid(), staff);
        service.updateStatus(uuid, active, user);
        return ok(null, "status.updated");
    }

    private ResponseEntity<ResponseData> ok(Object data, String message) {
        return ResponseEntity.ok(ResponseData.builder().statusCode(200).message(message).data(data).build());
    }

    /** The Excel file to fill in: one row per dish. */
    @GetMapping("/import-template")
    public ResponseEntity<byte[]> importTemplate() {
        access.require(getLoggedInUser(), RestaurantActivity.ITEM_ADD);
        byte[] bytes = importer.template(true);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"dishes-template.xlsx\"")
                .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .body(bytes);
    }

    /** Upload the filled Excel file: dishs are created, rows that cannot be saved are listed with the reason. */
    @PostMapping(value = "/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ResponseData> importItems(@RequestPart("file") MultipartFile file) {
        SystemUser user = getLoggedInUser();
        RestaurantStaff staff = access.require(user, RestaurantActivity.ITEM_ADD);
        return ok(importer.importItems(true, staff.getRestaurant().getUuid(), file, user), "record.saved");
    }
}
