package com.bt.fretchain.primary.controller.admin;

import com.bt.fretchain.bean.ResponseData;
import com.bt.fretchain.primary.controller._BaseController;
import com.bt.fretchain.primary.serviceImpl.CmsPageService;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.Setter;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/** Admin: edit the legal and information pages (English and French). Covered by the Settings permission. */
@RestController
@RequestMapping("/admin/api/cms-page")
@RequiredArgsConstructor
public class CmsPageController extends _BaseController {

    private final CmsPageService pages;

    @Getter @Setter
    public static class UpdateRequest {
        private String titleEn;
        private String titleFr;
        private String contentEn;
        private String contentFr;
        private Boolean published;
    }

    @GetMapping("/list")
    public ResponseEntity<ResponseData> list() {
        return ok(pages.adminList(), "record.list.fetched");
    }

    @GetMapping("/{slug}")
    public ResponseEntity<ResponseData> get(@PathVariable String slug) {
        return ok(pages.adminGet(slug), "record.fetched");
    }

    @PutMapping("/{slug}")
    public ResponseEntity<ResponseData> update(@PathVariable String slug, @RequestBody UpdateRequest r) {
        return ok(pages.adminUpdate(slug, r.getTitleEn(), r.getTitleFr(), r.getContentEn(), r.getContentFr(), r.getPublished(), getLoggedInUser()), "record.updated");
    }

    private ResponseEntity<ResponseData> ok(Object data, String message) {
        return ResponseEntity.ok(ResponseData.builder().statusCode(200).message(message).data(data).build());
    }
}
