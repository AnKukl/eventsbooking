package com.example.eventsbooking.outbox;

import com.example.eventsbooking.cleanup.ClusterLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Drives {@link OutboxRelay}. The relay runs on every instance (rows are shared out by SKIP LOCKED, not by a cluster
 * lock); the cleanup of published rows runs on one instance at a time.
 */
@Component
@ConditionalOnProperty(name = "app.scheduling.enabled", havingValue = "true", matchIfMissing = true)
class OutboxRelayScheduler {

    static final String CLEANUP_LOCK = "outbox-cleanup";
    private static final Logger log = LoggerFactory.getLogger(OutboxRelayScheduler.class);

    private final OutboxRelay relay;
    private final OutboxProperties properties;
    private final ClusterLock lock;

    OutboxRelayScheduler(OutboxRelay relay, OutboxProperties properties, ClusterLock lock) {
        this.relay = relay;
        this.properties = properties;
        this.lock = lock;
    }

    /** Keeps taking batches while they come back full, so a backlog drains in one tick instead of one batch a tick. */
    @Scheduled(fixedDelayString = "${app.outbox.relay-interval:PT1S}")
    void relay() {
        try {
            int sent;
            do {
                sent = relay.publishPending();
            } while (sent == properties.batchSize());
        } catch (RuntimeException e) {
            // the next tick retries; an exception must not stop the scheduled task
            log.error("Outbox relay run failed", e);
        }
    }

    @Scheduled(cron = "${app.outbox.cleanup-cron:0 15 3 * * *}")
    void cleanup() {
        try {
            lock.runExclusive(CLEANUP_LOCK, () -> relay.removePublished(properties.retention()))
                    .ifPresent(removed -> log.info("Removed {} published outbox messages", removed));
        } catch (RuntimeException e) {
            log.error("Outbox cleanup failed", e);
        }
    }
}
