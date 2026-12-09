package com.bt.fretchain.primary.serviceImpl;

import com.bt.fretchain.exception.BadRequestException;
import com.bt.fretchain.exception.ResourceNotFoundException;
import com.bt.fretchain.primary.pojo.CmsPage;
import com.bt.fretchain.primary.pojo.SystemUser;
import com.bt.fretchain.primary.repository.CmsPageRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * The text pages (terms, privacy policy ...) kept by the admin and shown in the apps and on the website.
 * The standard pages are created at start-up with a starter text in English and French, which the admin then edits.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CmsPageService implements ApplicationRunner {

    private static final int MAX_CHARS = 60_000;

    /** slug, audience, order, English title, French title */
    private static final String[][] STANDARD = {
            {"terms-and-conditions", "ALL", "1", "Terms and Conditions", "Conditions Générales d'Utilisation"},
            {"privacy-policy", "ALL", "2", "Privacy Policy", "Politique de Confidentialité"},
            {"refund-and-cancellation", "CUSTOMER", "3", "Refund and Cancellation Policy", "Politique de Remboursement et d'Annulation"},
            {"delivery-policy", "CUSTOMER", "4", "Delivery Policy", "Politique de Livraison"},
            {"driver-terms", "DRIVER", "5", "Driver Terms", "Conditions Chauffeur"},
            {"about-us", "ALL", "6", "About Fretchain", "À propos de Fretchain"},
    };

    private final CmsPageRepository repo;

    // ------------------------------------------------------------------ start-up: the standard pages exist

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        for (String[] s : STANDARD) {
            if (repo.findBySlugAndDeletedFalse(s[0]).isPresent()) continue;
            CmsPage p = new CmsPage();
            p.setSlug(s[0]); p.setAudience(s[1]); p.setSortOrder(Integer.parseInt(s[2])); p.setTitleEn(s[3]); p.setTitleFr(s[4]);
            p.setContentEn(read(s[0] + ".en.md")); p.setContentFr(read(s[0] + ".fr.md"));
            repo.save(p);
            log.info("Created the standard page {}", s[0]);
        }
    }

    private static String read(String file) {
        try (var in = new ClassPathResource("cms/" + file).getInputStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }

    // ------------------------------------------------------------------ public

    @Transactional(readOnly = true)
    public List<Map<String, Object>> publicList(String lang, String audience) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (CmsPage p : repo.findByDeletedFalseOrderBySortOrderAscSlugAsc()) {
            if (!Boolean.TRUE.equals(p.getPublished())) continue;
            if (audience != null && !audience.isBlank() && !"ALL".equals(p.getAudience()) && !p.getAudience().equalsIgnoreCase(audience)) continue;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("slug", p.getSlug());
            m.put("title", title(p, lang));
            m.put("updatedAt", p.getModifiedAt());
            out.add(m);
        }
        return out;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> publicGet(String slug, String lang) {
        CmsPage p = repo.findBySlugAndDeletedFalse(slug).filter(x -> Boolean.TRUE.equals(x.getPublished()))
                .orElseThrow(() -> new ResourceNotFoundException("record.notfound"));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("slug", p.getSlug());
        m.put("title", title(p, lang));
        m.put("content", content(p, lang));
        m.put("version", p.getVersion());
        m.put("updatedAt", p.getModifiedAt());
        return m;
    }

    /** A complete, styled web page (for the website and for links in emails). */
    @Transactional(readOnly = true)
    public String html(String slug, String lang, String company) {
        Map<String, Object> p = publicGet(slug, lang);
        boolean fr = "fr".equalsIgnoreCase(lang);
        String updated = p.get("updatedAt") == null ? "" : String.valueOf(p.get("updatedAt")).substring(0, 10);
        return "<!doctype html><html lang=\"" + (fr ? "fr" : "en") + "\"><head><meta charset=\"utf-8\">"
                + "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\"><title>" + MarkdownLite.esc(String.valueOf(p.get("title"))) + " | " + MarkdownLite.esc(company) + "</title>"
                + "<style>body{font-family:-apple-system,Segoe UI,Roboto,Helvetica,Arial,sans-serif;color:#1f2937;background:#f5f7fa;margin:0}"
                + "header{background:#1F9EEE;color:#fff;padding:18px 20px;font-weight:700;font-size:20px}"
                + "main{max-width:760px;margin:0 auto;padding:24px 20px 60px;background:#fff;min-height:70vh}"
                + "h1{font-size:28px;margin:8px 0 16px}h2{font-size:20px;margin:28px 0 8px;color:#0A78C2}h3{font-size:17px}"
                + "p,li{line-height:1.65;font-size:16px}a{color:#0A78C2}.meta{color:#6b7280;font-size:13px;margin-top:-6px}"
                + ".lang{float:right;font-size:14px;font-weight:600}.lang a{color:#fff;margin-left:10px}</style></head><body>"
                + "<header>" + MarkdownLite.esc(company) + "<span class=\"lang\"><a href=\"?lang=en\">EN</a><a href=\"?lang=fr\">FR</a></span></header><main>"
                + MarkdownLite.toHtml(String.valueOf(p.get("content")))
                + (updated.isEmpty() ? "" : "<p class=\"meta\">" + (fr ? "Dernière mise à jour : " : "Last updated: ") + updated + "</p>")
                + "</main></body></html>";
    }

    // ------------------------------------------------------------------ admin

    @Transactional(readOnly = true)
    public List<Map<String, Object>> adminList() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (CmsPage p : repo.findByDeletedFalseOrderBySortOrderAscSlugAsc()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("slug", p.getSlug());
            m.put("titleEn", p.getTitleEn());
            m.put("titleFr", p.getTitleFr());
            m.put("audience", p.getAudience());
            m.put("published", p.getPublished());
            m.put("version", p.getVersion());
            m.put("updatedAt", p.getModifiedAt());
            m.put("frenchMissing", p.getContentFr() == null || p.getContentFr().isBlank());
            out.add(m);
        }
        return out;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> adminGet(String slug) {
        CmsPage p = repo.findBySlugAndDeletedFalse(slug).orElseThrow(() -> new ResourceNotFoundException("record.notfound"));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("slug", p.getSlug());
        m.put("audience", p.getAudience());
        m.put("titleEn", p.getTitleEn());
        m.put("titleFr", p.getTitleFr());
        m.put("contentEn", p.getContentEn());
        m.put("contentFr", p.getContentFr());
        m.put("published", p.getPublished());
        m.put("version", p.getVersion());
        m.put("updatedAt", p.getModifiedAt());
        return m;
    }

    @Transactional
    public Map<String, Object> adminUpdate(String slug, String titleEn, String titleFr, String contentEn, String contentFr, Boolean published, SystemUser user) {
        CmsPage p = repo.findBySlugAndDeletedFalse(slug).orElseThrow(() -> new ResourceNotFoundException("record.notfound"));
        if (titleEn == null || titleEn.isBlank()) throw new BadRequestException("cms.title.required");
        if (contentEn == null || contentEn.isBlank()) throw new BadRequestException("cms.content.required");
        if (contentEn.length() > MAX_CHARS || (contentFr != null && contentFr.length() > MAX_CHARS)) throw new BadRequestException("cms.content.toolong");
        p.setTitleEn(titleEn.trim());
        p.setTitleFr(titleFr == null || titleFr.isBlank() ? null : titleFr.trim());
        p.setContentEn(contentEn);
        p.setContentFr(contentFr == null || contentFr.isBlank() ? null : contentFr);
        if (published != null) p.setPublished(published);
        p.setVersion((p.getVersion() == null ? 1 : p.getVersion()) + 1);
        p.setModifiedBy(user == null ? null : user.getRecordId());
        repo.save(p);
        return adminGet(slug);
    }

    // ------------------------------------------------------------------ helpers

    private static boolean fr(String lang) { return lang != null && lang.toLowerCase().startsWith("fr"); }

    private static String title(CmsPage p, String lang) {
        return fr(lang) && p.getTitleFr() != null && !p.getTitleFr().isBlank() ? p.getTitleFr() : p.getTitleEn();
    }

    /** French when asked and written, otherwise English (a page is never empty). */
    private static String content(CmsPage p, String lang) {
        return fr(lang) && p.getContentFr() != null && !p.getContentFr().isBlank() ? p.getContentFr() : p.getContentEn();
    }
}
