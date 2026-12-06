package com.bt.fretchain.primary.serviceImpl;

import com.bt.fretchain.primary.finance.FinanceCalculator;
import com.bt.fretchain.primary.pojo.*;
import com.bt.fretchain.primary.repository.FreightOrderChargeRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;

/**
 * What a driver sees as the value of a job: what HE earns, never what the customer pays (that includes VAT, insurance, the
 * shop's items and any coupon). A fleet owner's driver sees no amount: the money goes to the fleet owner, who pays him.
 * The figure is an estimate: waiting time is added after the delivery.
 */
@Component
@RequiredArgsConstructor
public class EarningEstimator {

    private final FinanceSettingService settings;
    private final FreightOrderChargeRepository charges;
    private final DispatchService dispatch;

    /** Freight: the taxable lines (transport and extras) minus Fretchain's commission. Null when the driver is not paid directly. */
    public BigDecimal freight(FreightOrder o, Driver d) {
        if (d == null || d.getVendor() != null || o.getRecordId() == null) return null;
        BigDecimal base = BigDecimal.ZERO;
        for (FreightOrderCharge c : charges.findByFreightOrder_RecordIdOrderBySortOrderAscRecordIdAsc(o.getRecordId())) {
            if (Boolean.TRUE.equals(c.getTaxable()) && !"COUPON".equals(c.getCode()) && !"INSURANCE".equals(c.getCode())) base = base.add(c.getAmount());
        }
        BigDecimal pct = nz(settings.current().getFreightCommissionPercent());
        return FinanceCalculator.deliverySplit(base, pct).earning();
    }

    /** Shop / food: the delivery fee minus the commission that applies to this driver. Null for a fleet owner's driver. */
    public BigDecimal store(StoreOrder o, Driver d) {
        if (d == null || o.getDeliveryFee() == null) return null;
        FinanceSetting s = settings.current();
        BigDecimal pct;
        if (d.getVendor() == null) {
            pct = nz(s.getIndependentDriverCommissionPercent());
        } else if (dispatch.dedicatedVendorIds().contains(d.getVendor().getRecordId())) {
            pct = nz(s.getStoreDriverCommissionPercent());      // the store's own fleet
        } else {
            return null;                                        // a fleet owner's driver: the owner is paid
        }
        return FinanceCalculator.deliverySplit(o.getDeliveryFee(), pct).earning();
    }

    private static BigDecimal nz(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }
}
