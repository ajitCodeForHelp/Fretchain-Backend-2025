package com.bt.fretchain.primary.controller.partner.shop;

import com.bt.fretchain.bean.ResponseData;
import com.bt.fretchain.primary.controller._BaseController;
import com.bt.fretchain.primary.dto.ShopItemDTO;
import com.bt.fretchain.primary.pojo.ShopStaff;
import com.bt.fretchain.primary.pojo.SystemUser;
import com.bt.fretchain.primary.pojo.enums.ShopActivity;
import com.bt.fretchain.primary.service.ShopItemService;
import com.bt.fretchain.primary.serviceImpl.ShopAccessService;
import com.bt.fretchain.primary.controller.partner.PartnerRequestValidator;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import com.bt.fretchain.primary.importer.StoreItemImportService;

/** Shop login: own items. The shop always comes from the logged-in user. */
@RestController
@RequestMapping("/partner/api/shop-item")
@RequiredArgsConstructor
public class PartnerShopItemController extends _BaseController {

    private final StoreItemImportService importer;
    private final ShopItemService service;
    private final ShopAccessService access;
    private final PartnerRequestValidator validator;

    @PostMapping("/save")
    @Transactional
    public ResponseEntity<ResponseData> save(@RequestBody ShopItemDTO.SaveOrUpdate request) {
        SystemUser user = getLoggedInUser();
        ShopStaff staff = access.require(user, ShopActivity.ITEM_ADD);
        request.setShopUuid(staff.getShop().getUuid());
        return ok(service.save(validator.validate(request), user), "record.saved");
    }

    @PutMapping("/{uuid}")
    @Transactional
    public ResponseEntity<ResponseData> update(@PathVariable String uuid,
                                               @RequestBody ShopItemDTO.SaveOrUpdate request) {
        SystemUser user = getLoggedInUser();
        ShopStaff staff = access.require(user, ShopActivity.ITEM_EDIT);
        access.ensureSameShop(service.getById(uuid).getShopUuid(), staff);
        request.setShopUuid(staff.getShop().getUuid());
        return ok(service.update(uuid, validator.validate(request), user), "record.updated");
    }

    @GetMapping("/{uuid}")
    @Transactional(readOnly = true)
    public ResponseEntity<ResponseData> getById(@PathVariable String uuid) {
        ShopStaff staff = access.require(getLoggedInUser(), ShopActivity.ITEM_VIEW);
        ShopItemDTO.Detail detail = service.getById(uuid);
        access.ensureSameShop(detail.getShopUuid(), staff);
        return ok(detail, "record.fetched");
    }

    @PostMapping("/list")
    @Transactional(readOnly = true)
    public ResponseEntity<ResponseData> list(@RequestBody ShopItemDTO.ListOrSearchData request) {
        ShopStaff staff = access.require(getLoggedInUser(), ShopActivity.ITEM_VIEW);
        request.setShopUuid(staff.getShop().getUuid());
        return ok(service.getListData(request), "record.list.fetched");
    }

    @PatchMapping("/{uuid}/status")
    @Transactional
    public ResponseEntity<ResponseData> updateStatus(@PathVariable String uuid, @RequestParam Boolean active) {
        SystemUser user = getLoggedInUser();
        ShopStaff staff = access.require(user, ShopActivity.ITEM_STATUS);
        access.ensureSameShop(service.getById(uuid).getShopUuid(), staff);
        service.updateStatus(uuid, active, user);
        return ok(null, "status.updated");
    }

    private ResponseEntity<ResponseData> ok(Object data, String message) {
        return ResponseEntity.ok(ResponseData.builder().statusCode(200).message(message).data(data).build());
    }

    /** The Excel file to fill in: one row per item. */
    @GetMapping("/import-template")
    public ResponseEntity<byte[]> importTemplate() {
        access.require(getLoggedInUser(), ShopActivity.ITEM_ADD);
        byte[] bytes = importer.template(false);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"items-template.xlsx\"")
                .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .body(bytes);
    }

    /** Upload the filled Excel file: items are created, rows that cannot be saved are listed with the reason. */
    @PostMapping(value = "/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ResponseData> importItems(@RequestPart("file") MultipartFile file) {
        SystemUser user = getLoggedInUser();
        ShopStaff staff = access.require(user, ShopActivity.ITEM_ADD);
        return ok(importer.importItems(false, staff.getShop().getUuid(), file, user), "record.saved");
    }
}
