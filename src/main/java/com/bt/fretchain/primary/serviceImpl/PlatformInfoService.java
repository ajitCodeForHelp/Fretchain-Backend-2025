package com.bt.fretchain.primary.serviceImpl;

import com.bt.fretchain.primary.pojo.PlatformSetting;
import com.bt.fretchain.primary.repository.PlatformSettingRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The company details the admin keeps in Settings → Platform, read by the apps and the maintenance gate. Kept in memory for a
 * few seconds so a busy API does not read the database on every request; saving the settings clears it at once.
 */
@Service
@RequiredArgsConstructor
public class PlatformInfoService {

    private static final long TTL_MS = 10_000;
    private static final String DEFAULT_SUPPORT_EMAIL = "info@fretchain.co";

    private final PlatformSettingRepository repo;
    private final FinanceSettingService financeSettings;
    private volatile PlatformSetting cached;
    private volatile long loadedAt;

    public void evict() { loadedAt = 0; }

    public PlatformSetting current() {
        PlatformSetting c = cached;
        if (c == null || System.currentTimeMillis() - loadedAt > TTL_MS) {
            c = repo.findTopByOrderByRecordIdAsc().orElseGet(PlatformSetting::new);
            cached = c;
            loadedAt = System.currentTimeMillis();
        }
        return c;
    }

    public boolean maintenance() { return Boolean.TRUE.equals(current().getPlatformMaintenanceMode()); }

    /** What the customer and driver apps may know (no internal fields). */
    public Map<String, Object> publicView() {
        PlatformSetting p = current();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("companyName", p.getCompanyName());
        m.put("companyAddress", p.getCompanyAddress());
        m.put("logoUrl", p.getLogoUrl());
        m.put("websiteUrl", p.getWebsiteUrl());
        m.put("supportEmail", blank(p.getSupportEmail()) ? DEFAULT_SUPPORT_EMAIL : p.getSupportEmail());
        m.put("supportPhone", p.getSupportPhone());
        m.put("supportWhatsapp", p.getSupportWhatsapp());
        m.put("supportHours", p.getSupportHours());
        m.put("currencyCode", blank(p.getCurrencyCode()) ? "XAF" : p.getCurrencyCode());
        m.put("currencySymbol", blank(p.getCurrencySymbol()) ? "XAF" : p.getCurrencySymbol());
        m.put("privacyPolicyUrl", p.getPrivacyPolicyUrl());
        m.put("termsConditionUrl", p.getTermsConditionUrl());
        m.put("facebookUrl", p.getFacebookUrl());
        m.put("instagramUrl", p.getInstagramUrl());
        m.put("linkedinUrl", p.getLinkedinUrl());
        m.put("youtubeUrl", p.getYoutubeUrl());
        m.put("twitterUrl", p.getTwitterUrl());
        m.put("customerAppUrl", p.getCustomerAppUrl());
        m.put("driverAppUrl", p.getDriverAppUrl());
        // shop and food delivery is priced from the vehicle category chosen in Finance rules and the distance: the fee is known at checkout
        boolean byDistance = false;
        try { byDistance = financeSettings.current().getStoreDeliveryCategory() != null; } catch (Exception e) { /* settings not created yet */ }
        m.put("storeDeliveryByDistance", byDistance);
        m.put("maintenance", maintenance());
        m.put("maintenanceMessage", p.getMaintenanceMessage());
        m.put("minCustomerAppVersion", p.getMinCustomerAppVersion());
        m.put("minDriverAppVersion", p.getMinDriverAppVersion());
        return m;
    }

    private static boolean blank(String s) { return s == null || s.isBlank(); }
}
