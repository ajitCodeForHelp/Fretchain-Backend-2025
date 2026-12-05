package com.bt.fretchain.primary.serviceImpl;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;

/**
 * Addresses from Google are longer than the old 100-character column (an order with such a pickup failed with "Something went
 * wrong"). Hibernate's automatic schema update never widens an existing column, so it is done here, once: the column becomes
 * 500 characters wherever it is still shorter.
 */
@Slf4j
@Component
public class AddressColumnsMigration implements ApplicationRunner {

    private static final String[][] COLUMNS = {
            {"freight_order_addresses", "address_name", "500"},
            {"customer_addresses", "address_name", "500"},
    };

    @PersistenceContext
    private EntityManager em;

    private final TransactionTemplate tx;

    public AddressColumnsMigration(org.springframework.transaction.PlatformTransactionManager tm) {
        this.tx = new TransactionTemplate(tm);
    }

    @Override
    public void run(ApplicationArguments args) {
        for (String[] c : COLUMNS) {
            try {
                tx.executeWithoutResult(status -> {
                    List<?> rows = em.createNativeQuery("select character_maximum_length from information_schema.columns where table_schema = database() and table_name = ?1 and column_name = ?2")
                            .setParameter(1, c[0]).setParameter(2, c[1]).getResultList();
                    int want = Integer.parseInt(c[2]);
                    if (!rows.isEmpty() && rows.get(0) instanceof Number n && n.intValue() < want) {
                        em.createNativeQuery("alter table " + c[0] + " modify column " + c[1] + " varchar(" + want + ") null").executeUpdate();
                        log.info("Widened {}.{} to {} characters", c[0], c[1], want);
                    }
                });
            } catch (Exception e) {
                log.warn("Could not widen {}.{}: {}", c[0], c[1], e.getMessage());
            }
        }
    }
}
