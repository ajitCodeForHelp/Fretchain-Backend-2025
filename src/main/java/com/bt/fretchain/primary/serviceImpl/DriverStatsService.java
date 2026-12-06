package com.bt.fretchain.primary.serviceImpl;

import com.bt.fretchain.primary.pojo.Driver;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.Getter;
import lombok.Setter;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** What the driver's home screen shows for today: what he earned and how many orders he delivered. */
@Service
public class DriverStatsService {

    @Getter
    @Setter
    public static class Today {
        /** Null for a fleet owner's driver: his earnings go to the fleet owner. */
        private BigDecimal earned;
        private long delivered;
    }

    @PersistenceContext
    private EntityManager em;

    @Transactional(readOnly = true)
    public Today today(Driver d) {
        LocalDateTime from = LocalDate.now().atStartOfDay();
        Today t = new Today();
        if (d.getVendor() == null) {
            List<?> sum = em.createQuery("select coalesce(sum(t.amount), 0) from WalletTransaction t where t.wallet.ownerType = com.bt.fretchain.primary.pojo.enums.WalletOwnerType.DRIVER "
                            + "and t.wallet.ownerId = :id and t.type = com.bt.fretchain.primary.pojo.enums.WalletTxnType.EARNING and t.credit = true and t.createdAt >= :from")
                    .setParameter("id", d.getRecordId()).setParameter("from", from).getResultList();
            t.setEarned(sum.isEmpty() || sum.get(0) == null ? BigDecimal.ZERO : new BigDecimal(sum.get(0).toString()));
        }
        long freight = ((Number) em.createQuery("select count(distinct l.freightOrder.recordId) from FreightOrderStatusLog l where l.orderStatus = com.bt.fretchain.primary.pojo.enums.OrderStatus.DELIVERED "
                        + "and l.statusTime >= :from and l.freightOrder.driver.recordId = :id")
                .setParameter("id", d.getRecordId()).setParameter("from", from).getSingleResult()).longValue();
        long store = ((Number) em.createQuery("select count(distinct l.order.recordId) from StoreOrderStatusLog l where l.status = com.bt.fretchain.primary.pojo.enums.StoreOrderStatus.DELIVERED "
                        + "and l.createdAt >= :from and l.order.driver.recordId = :id")
                .setParameter("id", d.getRecordId()).setParameter("from", from).getSingleResult()).longValue();
        t.setDelivered(freight + store);
        return t;
    }
}
