package com.example.eventsbooking.outbox;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

/**
 * Sends pending outbox messages to Kafka, oldest first, and stamps each one {@code published_at} once Kafka has
 * acknowledged it.
 *
 * <p><b>At least once.</b> The stamp is committed after the send: a crash in between sends the row again on the
 * next run, with the same message id, and the consumer drops the duplicate. A message is never lost: it stays
 * pending until Kafka acknowledges it, however long Kafka is down.
 *
 * <p><b>Several instances.</b> A run locks its batch with {@code FOR UPDATE SKIP LOCKED}: another instance running
 * at the same moment skips those rows and takes the next ones, so no message is sent by two instances at once.
 *
 * <p><b>Order.</b> Rows go out in id order and a run stops at the first failure, so a message is not sent ahead of
 * an earlier one that failed. The order between two instances is not guaranteed; that is fine while every message
 * key (a booking) has one message.
 */
public class OutboxRelay {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);
    private static final int MAX_ERROR_LENGTH = 1000;

    private final JdbcTemplate jdbc;
    private final TransactionTemplate transaction;
    private final KafkaTemplate<String, String> kafka;
    private final OutboxProperties properties;
    private final Clock clock;

    public OutboxRelay(JdbcTemplate jdbc, PlatformTransactionManager transactionManager,
            KafkaTemplate<String, String> kafka, OutboxProperties properties, Clock clock) {
        this.jdbc = jdbc;
        this.transaction = new TransactionTemplate(transactionManager);
        this.kafka = kafka;
        this.properties = properties;
        this.clock = clock;
    }

    /** Sends one batch; returns how many messages Kafka acknowledged. */
    public int publishPending() {
        Integer sent = transaction.execute(status -> {
            List<Pending> batch = jdbc.query("""
                    SELECT id, message_id, topic, message_key, payload FROM outbox
                    WHERE published_at IS NULL
                    ORDER BY id
                    LIMIT ?
                    FOR UPDATE SKIP LOCKED
                    """, (rs, n) -> new Pending(rs.getLong("id"), rs.getString("message_id"), rs.getString("topic"),
                    rs.getString("message_key"), rs.getString("payload")), properties.batchSize());
            int done = 0;
            for (Pending message : batch) {
                try {
                    send(message);
                } catch (Exception e) {
                    recordFailure(message, e);
                    break;
                }
                jdbc.update("UPDATE outbox SET published_at = ? WHERE id = ?",
                        Timestamp.from(clock.instant()), message.id());
                done++;
            }
            return done;
        });
        return sent == null ? 0 : sent;
    }

    /** Deletes published messages older than {@code retention}; pending ones are never deleted. */
    public int removePublished(Duration retention) {
        return jdbc.update("DELETE FROM outbox WHERE published_at IS NOT NULL AND published_at < ?",
                Timestamp.from(clock.instant().minus(retention)));
    }

    private void send(Pending message) throws Exception {
        try {
            kafka.send(message.topic(), message.key(), message.payload())
                    .get(properties.sendTimeout().toMillis(), TimeUnit.MILLISECONDS);
        } catch (ExecutionException e) {
            throw e.getCause() instanceof Exception cause ? cause : e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw e;
        }
    }

    private void recordFailure(Pending message, Exception e) {
        String error = e.getClass().getSimpleName() + ": " + e.getMessage();
        if (error.length() > MAX_ERROR_LENGTH) {
            error = error.substring(0, MAX_ERROR_LENGTH);
        }
        jdbc.update("UPDATE outbox SET attempts = attempts + 1, last_error = ? WHERE id = ?", error, message.id());
        // ids only: the payload is not logged
        log.warn("Outbox message {} to {} not sent yet, will retry: {}", message.messageId(), message.topic(), error);
    }

    private record Pending(long id, String messageId, String topic, String key, String payload) {
    }
}
