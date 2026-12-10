package com.bt.fretchain.configuration;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Runs a push-notification call (Firebase) AFTER the database transaction has committed, on a background thread.
 * Sending while the transaction is still open kept order / wallet / offer rows locked for as long as Firebase took to
 * answer, so a slow network made other requests fail with "Lock wait timeout exceeded". Now the push can never hold a
 * lock or slow the order down, and a failed push is only logged.
 */
public final class PushRunner {
    private static final Logger log = LoggerFactory.getLogger(PushRunner.class);
    private static final AtomicInteger N = new AtomicInteger();
    private static final ExecutorService POOL = Executors.newFixedThreadPool(4, (ThreadFactory) r -> {
        Thread t = new Thread(r, "push-" + N.incrementAndGet());
        t.setDaemon(true);
        return t;
    });

    private PushRunner() { }

    public static void run(String what, Runnable send) {
        Runnable safe = () -> {
            try {
                send.run();
            } catch (Exception e) {
                log.warn("{} failed: {}", what, e.getMessage());
            }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    POOL.execute(safe);
                }
            });
        } else {
            POOL.execute(safe);
        }
    }
}
