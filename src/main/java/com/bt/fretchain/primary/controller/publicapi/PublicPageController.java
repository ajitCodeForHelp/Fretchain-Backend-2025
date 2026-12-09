package com.bt.fretchain.primary.controller.publicapi;

import com.bt.fretchain.bean.ResponseData;
import com.bt.fretchain.primary.serviceImpl.CmsPageService;
import com.bt.fretchain.primary.serviceImpl.PlatformInfoService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;

/**
 * The legal and information pages, for the apps (JSON) and for the website (a ready web page).
 *   GET /public/api/pages?lang=fr&audience=CUSTOMER   list
 *   GET /public/api/pages/{slug}?lang=fr              one page as text (Markdown subset)
 *   GET /public/pages/{slug}?lang=fr                  one page as a complete web page: link to it from the website
 */
@RestController
@RequiredArgsConstructor
public class PublicPageController {

    private final CmsPageService pages;
    private final PlatformInfoService platform;

    @GetMapping("/public/api/pages")
    public ResponseEntity<ResponseData> list(@RequestParam(defaultValue = "en") String lang, @RequestParam(required = false) String audience) {
        return ResponseEntity.ok(ResponseData.builder().statusCode(200).message("record.list.fetched").data(pages.publicList(lang, audience)).build());
    }

    @GetMapping("/public/api/pages/{slug}")
    public ResponseEntity<ResponseData> one(@PathVariable String slug, @RequestParam(defaultValue = "en") String lang) {
        return ResponseEntity.ok(ResponseData.builder().statusCode(200).message("record.fetched").data(pages.publicGet(slug, lang)).build());
    }

    @GetMapping(value = "/public/pages/{slug}", produces = MediaType.TEXT_HTML_VALUE + ";charset=UTF-8")
    public ResponseEntity<byte[]> html(@PathVariable String slug, @RequestParam(defaultValue = "en") String lang) {
        String company = platform.current().getCompanyName();
        try {
            return ResponseEntity.ok(pages.html(slug, lang, company == null || company.isBlank() ? "Fretchain" : company).getBytes(StandardCharsets.UTF_8));
        } catch (RuntimeException e) {
            return ResponseEntity.status(404).contentType(MediaType.TEXT_HTML)
                    .body("<!doctype html><meta charset=\"utf-8\"><title>Not found</title><p>Page not found.</p>".getBytes(StandardCharsets.UTF_8));
        }
    }
}
