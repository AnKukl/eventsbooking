package com.example.eventsbooking.outbox;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.util.UUID;

/**
 * Writes a message to the {@code outbox} table; {@link OutboxRelay} sends it to Kafka after the commit.
 *
 * <p>Only inside the caller's transaction ({@link Propagation#MANDATORY}): the message must be committed together
 * with the change it announces, or rolled back with it. Called outside a transaction it would be committed on its
 * own, which is the dual write the outbox exists to remove, so that is refused.
 */
@Component
public class Outbox {

    private final JdbcTemplate jdbc;
    private final Clock clock;

    public Outbox(JdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /**
     * @param messageId the id consumers deduplicate by; it must also be the id inside {@code payload}
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void append(String topic, String key, UUID messageId, String payload) {
        jdbc.update("""
                INSERT INTO outbox (message_id, topic, message_key, payload, created_at)
                VALUES (?, ?, ?, ?, ?)
                """, messageId, topic, key, payload, Timestamp.from(clock.instant()));
    }
}
