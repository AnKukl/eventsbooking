package com.example.eventsbooking.outbox;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Clock;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(OutboxProperties.class)
class OutboxConfig {

    @Bean
    OutboxRelay outboxRelay(JdbcTemplate jdbc, PlatformTransactionManager transactionManager,
            KafkaTemplate<String, String> kafka, OutboxProperties properties, Clock clock) {
        return new OutboxRelay(jdbc, transactionManager, kafka, properties, clock);
    }

    /** Messages waiting for Kafka. Growing means Kafka is down or the relay is stuck: the thing to alert on. */
    @Bean
    Gauge outboxPendingGauge(MeterRegistry meters, JdbcTemplate jdbc) {
        return Gauge.builder("outbox.pending", jdbc, OutboxConfig::pending)
                .description("Outbox messages not yet sent to Kafka")
                .register(meters);
    }

    private static double pending(JdbcTemplate jdbc) {
        try {
            Long count = jdbc.queryForObject("SELECT count(*) FROM outbox WHERE published_at IS NULL", Long.class);
            return count == null ? 0 : count;
        } catch (RuntimeException e) {
            return Double.NaN;   // database unavailable: no value rather than a failed scrape
        }
    }
}
