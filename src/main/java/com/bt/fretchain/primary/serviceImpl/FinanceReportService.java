package com.bt.fretchain.primary.serviceImpl;

import com.bt.fretchain.primary.dto.FinanceDTO;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Admin > Finance: Fretchain's commissions (each kind separately), VAT, balances, withdrawals. Read from the ledger. */
@Service
@RequiredArgsConstructor
public class FinanceReportService {

    @PersistenceContext
    private EntityManager em;

    private final WalletService wallets;

    @Transactional
    public FinanceDTO.Report report() {
        wallets.releaseDue();
        FinanceDTO.Report r = new FinanceDTO.Report();

        for (Object[] row : rows("select t.category, sum(t.amount) from WalletTransaction t where t.wallet.ownerType = com.bt.fretchain.primary.pojo.enums.WalletOwnerType.PLATFORM"
                + " and t.type = com.bt.fretchain.primary.pojo.enums.WalletTxnType.COMMISSION group by t.category order by t.category")) {
            r.getCommissions().put(String.valueOf(row[0]), (BigDecimal) row[1]);
            r.setTotalCommission(r.getTotalCommission().add((BigDecimal) row[1]));
        }
        r.setCouponCostBorne(sum("select sum(t.amount) from WalletTransaction t where t.type = com.bt.fretchain.primary.pojo.enums.WalletTxnType.COUPON_COST"));
        r.setNetPlatformIncome(r.getTotalCommission().subtract(r.getCouponCostBorne()));
        r.setVatCollected(sum("select sum(t.amount) from WalletTransaction t where t.type = com.bt.fretchain.primary.pojo.enums.WalletTxnType.VAT"));

        for (Object[] row : rows("select w.ownerType, sum(w.availableBalance), sum(w.pendingBalance) from Wallet w group by w.ownerType")) {
            r.getAvailableByOwnerType().put(String.valueOf(row[0]), (BigDecimal) row[1]);
            r.getPendingByOwnerType().put(String.valueOf(row[0]), (BigDecimal) row[2]);
        }
        Object[] pending = em.createQuery("select coalesce(sum(w.amount),0), count(w) from WithdrawalRequest w where w.status in "
                + "(com.bt.fretchain.primary.pojo.enums.WithdrawalStatus.REQUESTED, com.bt.fretchain.primary.pojo.enums.WithdrawalStatus.APPROVED)", Object[].class).getSingleResult();
        r.setPendingWithdrawalsAmount((BigDecimal) pending[0]);
        r.setPendingWithdrawalsCount(((Number) pending[1]).longValue());
        Object[] paid = em.createQuery("select coalesce(sum(w.amount),0), count(w) from WithdrawalRequest w where w.status = com.bt.fretchain.primary.pojo.enums.WithdrawalStatus.PAID", Object[].class).getSingleResult();
        r.setCompletedWithdrawalsAmount((BigDecimal) paid[0]);
        r.setCompletedWithdrawalsCount(((Number) paid[1]).longValue());

        for (Object[] row : em.createQuery("select f.orderNumber, f.orderType, f.storeType, f.grandTotal, f.itemCommission, f.deliveryCommission, f.vatAmount, f.deliveryProvider, f.settledAt "
                + "from OrderFinancial f where f.settled = true order by f.settledAt desc", Object[].class).setMaxResults(15).getResultList()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("orderNumber", row[0]);
            m.put("orderType", row[1]);
            m.put("storeType", row[2]);
            m.put("grandTotal", row[3]);
            m.put("itemCommission", row[4]);
            m.put("deliveryCommission", row[5]);
            m.put("vat", row[6]);
            m.put("deliveryProvider", row[7] == null ? null : row[7].toString());
            m.put("settledAt", row[8]);
            r.getRecentSettlements().add(m);
        }
        return r;
    }

    private List<Object[]> rows(String jpql) {
        return em.createQuery(jpql, Object[].class).getResultList();
    }

    private BigDecimal sum(String jpql) {
        BigDecimal v = em.createQuery(jpql, BigDecimal.class).getSingleResult();
        return v == null ? BigDecimal.ZERO : v;
    }
}
