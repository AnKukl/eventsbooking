package com.example.eventsbooking.outbox;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * @param batchSize   how many pending messages one relay run takes (default 100)
 * @param sendTimeout how long the relay waits for Kafka to acknowledge one message (default 10s)
 * @param retention   how long a published message is kept before the cleanup removes it (default 7d)
 */
@ConfigurationProperties("app.outbox")
public record OutboxProperties(
        @DefaultValue("100") int batchSize,
        @DefaultValue("10s") Duration sendTimeout,
        @DefaultValue("7d") Duration retention) {
}
