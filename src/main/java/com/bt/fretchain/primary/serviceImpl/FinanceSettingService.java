package com.bt.fretchain.primary.serviceImpl;

import com.bt.fretchain.exception.BadRequestException;
import com.bt.fretchain.exception.ResourceNotFoundException;
import com.bt.fretchain.primary.dto.FinanceDTO;
import com.bt.fretchain.primary.pojo.FinanceSetting;
import com.bt.fretchain.primary.pojo.SystemPricing;
import com.bt.fretchain.primary.pojo.SystemUser;
import com.bt.fretchain.primary.pojo.VehicleCategory;
import com.bt.fretchain.primary.repository.FinanceSettingRepository;
import com.bt.fretchain.primary.repository.SystemPricingRepository;
import com.bt.fretchain.primary.repository.VehicleCategoryRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

/** Reads and edits the commission / coupon / wallet rules. A missing row means the client's defaults. */
@Service
@RequiredArgsConstructor
public class FinanceSettingService {

    private final FinanceSettingRepository repository;
    private final SystemPricingRepository pricingRepository;
    private final VehicleCategoryRepository categoryRepository;

    @Transactional(readOnly = true)
    public FinanceSetting current() {
        return repository.findTopByOrderByRecordIdAsc().orElseGet(FinanceSetting::new);
    }

    /** VAT percentage (Admin > Settings > Pricing > Tax). */
    @Transactional(readOnly = true)
    public BigDecimal vatPercent() {
        BigDecimal v = pricingRepository.findTopByOrderByRecordIdAsc().map(SystemPricing::getTaxPercentage).orElse(null);
        return v == null ? BigDecimal.ZERO : v;
    }

    @Transactional(readOnly = true)
    public FinanceDTO.Settings get() {
        return toDto(current());
    }

    @Transactional
    public FinanceDTO.Settings update(FinanceDTO.Settings r, SystemUser actor) {
        FinanceSetting s = repository.findTopByOrderByRecordIdAsc().orElseGet(FinanceSetting::new);
        s.setShopCommissionPercent(pct(r.getShopCommissionPercent(), s.getShopCommissionPercent()));
        s.setRestaurantCommissionPercent(pct(r.getRestaurantCommissionPercent(), s.getRestaurantCommissionPercent()));
        s.setIndependentDriverCommissionPercent(pct(r.getIndependentDriverCommissionPercent(), s.getIndependentDriverCommissionPercent()));
        s.setFleetOwnerCommissionPercent(pct(r.getFleetOwnerCommissionPercent(), s.getFleetOwnerCommissionPercent()));
        s.setStoreDriverCommissionPercent(pct(r.getStoreDriverCommissionPercent(), s.getStoreDriverCommissionPercent()));
        s.setFreightCommissionPercent(pct(r.getFreightCommissionPercent(), s.getFreightCommissionPercent()));
        if (r.getCouponFundedBy() != null) s.setCouponFundedBy(r.getCouponFundedBy());
        s.setCouponStoreSharePercent(pct(r.getCouponStoreSharePercent(), s.getCouponStoreSharePercent()));
        if (r.getVatOnItems() != null) s.setVatOnItems(r.getVatOnItems());
        if (r.getSettlementHoldHours() != null) {
            if (r.getSettlementHoldHours() < 0 || r.getSettlementHoldHours() > 24 * 30) throw new BadRequestException("finance.hold.invalid");
            s.setSettlementHoldHours(r.getSettlementHoldHours());
        }
        if (r.getMinWithdrawalAmount() != null) {
            if (r.getMinWithdrawalAmount().signum() < 0) throw new BadRequestException("finance.amount.invalid");
            s.setMinWithdrawalAmount(r.getMinWithdrawalAmount());
        }
        // blank clears the category (each store's flat fee applies again)
        if (r.getStoreDeliveryCategoryUuid() != null) {
            if (r.getStoreDeliveryCategoryUuid().isBlank()) {
                s.setStoreDeliveryCategory(null);
            } else {
                VehicleCategory c = categoryRepository.findByUuidAndDeletedFalse(r.getStoreDeliveryCategoryUuid())
                        .orElseThrow(() -> new ResourceNotFoundException("vehicle.category.notfound"));
                s.setStoreDeliveryCategory(c);
            }
        }
        if (s.getRecordId() == null) s.setCreatedBy(actor.getRecordId());
        if (r.getVatPercent() != null) {
            if (r.getVatPercent().signum() < 0 || r.getVatPercent().compareTo(BigDecimal.valueOf(100)) > 0) throw new BadRequestException("discount.percentage.invalid");
            SystemPricing sp = pricingRepository.findTopByOrderByRecordIdAsc().orElseGet(SystemPricing::new);
            sp.setTaxPercentage(r.getVatPercent());
            sp.setModifiedBy(actor.getRecordId());
            pricingRepository.save(sp);
        }
        s.setModifiedBy(actor.getRecordId());
        return toDto(repository.save(s));
    }

    private static BigDecimal pct(BigDecimal given, BigDecimal keep) {
        if (given == null) return keep;
        if (given.signum() < 0 || given.compareTo(BigDecimal.valueOf(100)) > 0) throw new BadRequestException("discount.percentage.invalid");
        return given;
    }

    private FinanceDTO.Settings toDto(FinanceSetting s) {
        FinanceDTO.Settings d = new FinanceDTO.Settings();
        d.setShopCommissionPercent(s.getShopCommissionPercent());
        d.setRestaurantCommissionPercent(s.getRestaurantCommissionPercent());
        d.setIndependentDriverCommissionPercent(s.getIndependentDriverCommissionPercent());
        d.setFleetOwnerCommissionPercent(s.getFleetOwnerCommissionPercent());
        d.setStoreDriverCommissionPercent(s.getStoreDriverCommissionPercent());
        d.setFreightCommissionPercent(s.getFreightCommissionPercent());
        d.setCouponFundedBy(s.getCouponFundedBy());
        d.setCouponStoreSharePercent(s.getCouponStoreSharePercent());
        d.setVatOnItems(s.getVatOnItems());
        d.setVatPercent(vatPercent());
        if (s.getStoreDeliveryCategory() != null) {
            d.setStoreDeliveryCategoryUuid(s.getStoreDeliveryCategory().getUuid());
            d.setStoreDeliveryCategoryName(s.getStoreDeliveryCategory().getNameEn());
        }
        d.setSettlementHoldHours(s.getSettlementHoldHours());
        d.setMinWithdrawalAmount(s.getMinWithdrawalAmount());
        return d;
    }
}
