package com.bt.fretchain.primary.serviceImpl;

import com.bt.fretchain.primary.dto.StoreOrderDTO;
import com.bt.fretchain.primary.pojo.Coupon;
import com.bt.fretchain.primary.pojo.CouponUsage;
import com.bt.fretchain.primary.pojo.FreightOrder;
import com.bt.fretchain.primary.pojo.SystemUser;
import com.bt.fretchain.primary.pojo.enums.CouponDiscountType;
import com.bt.fretchain.primary.pojo.enums.DeliveryService;
import com.bt.fretchain.primary.repository.CouponRepository;
import com.bt.fretchain.primary.repository.CouponUsageRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Coupons on freight orders. The discount comes off the taxable part of the price (transport and extras, not the insurance
 * premium); VAT is then charged on what is left. Fretchain bears the cost: the driver / fleet owner is paid as if there were
 * no coupon (see FreightFinanceService). Store coupons never apply to freight.
 */
@Service
@RequiredArgsConstructor
public class FreightCouponService {

    private final CouponRepository couponRepository;
    private final CouponUsageRepository usageRepository;

    /** coupon + discount, or the reason it cannot be used (NOT_FOUND, INACTIVE, NOT_APPLICABLE, NOT_STARTED, EXPIRED, MIN_ORDER, USED_UP, LIMIT_REACHED). */
    public record Result(Coupon coupon, BigDecimal discount, String issue) {
        public boolean ok() {
            return issue == null;
        }
    }

    @Transactional(readOnly = true)
    public Result evaluate(String code, BigDecimal base, SystemUser customer) {
        Coupon c = couponRepository.findByCouponCodeIgnoreCaseAndDeletedFalse(code.trim()).orElse(null);
        if (c == null) return bad("NOT_FOUND");
        LocalDateTime now = LocalDateTime.now();
        if (!c.isActive()) return bad("INACTIVE");
        if (c.ownedByStore() || !c.appliesTo(DeliveryService.FREIGHT)) return bad("NOT_APPLICABLE");
        if (c.getStartDate() != null && c.getStartDate().isAfter(now)) return bad("NOT_STARTED");
        if (c.getEndDate() != null && c.getEndDate().isBefore(now)) return bad("EXPIRED");
        if (c.getMinimumOrderAmount() != null && base.compareTo(c.getMinimumOrderAmount()) < 0) return bad("MIN_ORDER");
        if (c.getUsageLimit() != null && c.getUsageLimit() > 0 && c.getUsedCount() != null && c.getUsedCount() >= c.getUsageLimit()) return bad("USED_UP");
        if (c.getPerCustomerLimit() != null && c.getPerCustomerLimit() > 0
                && usageRepository.countByCoupon_RecordIdAndCustomer_RecordIdAndDeletedFalse(c.getRecordId(), customer.getRecordId()) >= c.getPerCustomerLimit()) {
            return bad("LIMIT_REACHED");
        }
        BigDecimal discount;
        if (c.getDiscountType() == CouponDiscountType.PERCENTAGE) {
            discount = base.multiply(c.getDiscountValue()).divide(BigDecimal.valueOf(100), 0, RoundingMode.HALF_UP);
            if (c.getMaxDiscountAmount() != null && c.getMaxDiscountAmount().signum() > 0) discount = discount.min(c.getMaxDiscountAmount());
        } else {
            discount = c.getDiscountValue();
        }
        discount = discount.min(base).max(BigDecimal.ZERO).setScale(0, RoundingMode.HALF_UP);
        return new Result(c, discount, null);
    }

    private static Result bad(String issue) {
        return new Result(null, BigDecimal.ZERO, issue);
    }

    /** Coupons the customer could use on a freight order now. */
    @Transactional(readOnly = true)
    public List<StoreOrderDTO.CouponInfo> available(SystemUser customer) {
        LocalDateTime now = LocalDateTime.now();
        List<StoreOrderDTO.CouponInfo> out = new ArrayList<>();
        for (Coupon c : couponRepository.findAll()) {
            if (c.isDeleted() || !c.isActive() || c.ownedByStore() || !c.appliesTo(DeliveryService.FREIGHT)
                    || (c.getStartDate() != null && c.getStartDate().isAfter(now))
                    || (c.getEndDate() != null && c.getEndDate().isBefore(now))
                    || (c.getUsageLimit() != null && c.getUsageLimit() > 0 && c.getUsedCount() != null && c.getUsedCount() >= c.getUsageLimit())) {
                continue;
            }
            if (c.getPerCustomerLimit() != null && c.getPerCustomerLimit() > 0
                    && usageRepository.countByCoupon_RecordIdAndCustomer_RecordIdAndDeletedFalse(c.getRecordId(), customer.getRecordId()) >= c.getPerCustomerLimit()) {
                continue;
            }
            StoreOrderDTO.CouponInfo i = new StoreOrderDTO.CouponInfo();
            i.setCode(c.getCouponCode());
            i.setTitle(c.getTitleEn());
            i.setDescription(c.getDescriptionEn());
            i.setDiscountType(c.getDiscountType() == null ? null : c.getDiscountType().name());
            i.setDiscountValue(c.getDiscountValue());
            i.setMaxDiscountAmount(c.getMaxDiscountAmount());
            i.setMinimumOrderAmount(c.getMinimumOrderAmount());
            i.setValidUntil(c.getEndDate());
            out.add(i);
        }
        return out;
    }

    /** The order is placed: the coupon is used up once for this customer. */
    @Transactional
    public void use(FreightOrder o, Coupon c, SystemUser customer, BigDecimal discount) {
        c.setUsedCount((c.getUsedCount() == null ? 0 : c.getUsedCount()) + 1);
        couponRepository.save(c);
        CouponUsage u = new CouponUsage();
        u.setCoupon(c);
        u.setCustomer(customer);
        u.setFreightOrder(o);
        u.setDiscountAmount(discount);
        usageRepository.save(u);
    }

    /** The order was cancelled before delivery: the coupon can be used again. Safe to call twice. */
    @Transactional
    public void release(FreightOrder o) {
        for (CouponUsage u : usageRepository.findByFreightOrder_RecordIdAndDeletedFalse(o.getRecordId())) {
            u.setDeleted(true);
            usageRepository.save(u);
            Coupon c = u.getCoupon();
            c.setUsedCount(Math.max(0, (c.getUsedCount() == null ? 0 : c.getUsedCount()) - 1));
            couponRepository.save(c);
        }
    }
}
