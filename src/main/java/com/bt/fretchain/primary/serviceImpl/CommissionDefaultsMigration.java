package com.bt.fretchain.primary.serviceImpl;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Before commissions were used, an empty commission was saved as 0. Now empty means "the platform default" and 0 means a real
 * 0%, so the old zeros are turned back into empty once. Runs only while no order has been settled (afterwards a 0 is deliberate).
 */
@Slf4j
@Component
public class CommissionDefaultsMigration implements ApplicationRunner {

    @PersistenceContext
    private EntityManager em;

    private final TransactionTemplate tx;

    public CommissionDefaultsMigration(org.springframework.transaction.PlatformTransactionManager tm) {
        this.tx = new TransactionTemplate(tm);
    }

    @Override
    public void run(ApplicationArguments args) {
        try {
            tx.executeWithoutResult(s -> {
                Number settled = (Number) em.createQuery("select count(f) from OrderFinancial f where f.settled = true").getSingleResult();
                if (settled.longValue() > 0) return;
                int n = em.createQuery("update ShopMaster s set s.commissionPercentage = null where s.commissionPercentage = 0").executeUpdate()
                        + em.createQuery("update RestaurantMaster r set r.commissionPercentage = null where r.commissionPercentage = 0").executeUpdate()
                        + em.createQuery("update VendorMaster v set v.commissionPercentage = null where v.commissionPercentage = 0").executeUpdate();
                if (n > 0) log.info("Reset {} saved 0% commissions to 'platform default'", n);
            });
        } catch (Exception e) {
            log.warn("Could not reset old commission values: {}", e.getMessage());   // never block startup
        }
    }
}
