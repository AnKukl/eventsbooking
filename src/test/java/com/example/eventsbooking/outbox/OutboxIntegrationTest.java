package com.example.eventsbooking.outbox;

import com.example.eventsbooking.booking.BookingCreated;
import com.example.eventsbooking.booking.BookingService;
import com.example.eventsbooking.event.Event;
import com.example.eventsbooking.event.EventRequest;
import com.example.eventsbooking.event.EventService;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.test.context.TestConstructor;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The outbox on a real PostgreSQL: the message is written in the transaction of the change it announces, and the
 * relay delivers every pending message to Kafka once, keeps it when Kafka is down, and never sends it twice when two
 * instances run the relay at the same time.
 */
@SpringBootTest(properties = {
        "spring.flyway.enabled=true",
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.jpa.properties.hibernate.boot.allow_jdbc_metadata_access=true"
})
@Testcontainers
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
class OutboxIntegrationTest {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17");

    private final EventService events;
    private final BookingService bookings;
    private final Outbox outbox;
    private final JdbcTemplate jdbc;
    private final PlatformTransactionManager transactionManager;
    private final MeterRegistry meters;
    private final JsonMapper mapper = JsonMapper.builder().build();

    OutboxIntegrationTest(EventService events, BookingService bookings, Outbox outbox, JdbcTemplate jdbc,
            PlatformTransactionManager transactionManager, MeterRegistry meters) {
        this.events = events;
        this.bookings = bookings;
        this.outbox = outbox;
        this.jdbc = jdbc;
        this.transactionManager = transactionManager;
        this.meters = meters;
    }

    @BeforeEach
    void emptyOutbox() {
        jdbc.update("delete from outbox");
    }

    // ---------- writing: same transaction as the change ----------

    @Test
    void confirmingABookingWritesBookingCreatedToTheOutbox() throws Exception {
        long eventId = newEvent();
        long bookingId = bookings.book(eventId, 42L).getId();
        assertThat(pending()).as("a hold is not announced").isZero();

        bookings.confirm(bookingId, 42L);

        Map<String, Object> row = jdbc.queryForMap("select * from outbox");
        assertThat(row.get("topic")).isEqualTo(BookingCreated.TOPIC);
        assertThat(row.get("message_key")).isEqualTo(String.valueOf(bookingId));
        assertThat(row.get("published_at")).isNull();
        JsonNode payload = mapper.readTree((String) row.get("payload"));
        assertThat(payload.get("bookingId").asLong()).isEqualTo(bookingId);
        assertThat(payload.get("targetEventId").asLong()).isEqualTo(eventId);
        assertThat(payload.get("userId").asLong()).isEqualTo(42L);
        // the consumer deduplicates by eventId: it is fixed when the row is written, not when it is sent
        assertThat(payload.get("eventId").asString()).isEqualTo(row.get("message_id").toString());
    }

    @Test
    void confirmingTwiceWritesOneMessage() {
        long bookingId = bookings.book(newEvent(), 42L).getId();

        bookings.confirm(bookingId, 42L);
        bookings.confirm(bookingId, 42L);

        assertThat(pending()).isEqualTo(1);
    }

    @Test
    void aMessageWrittenInATransactionThatRollsBackIsGoneWithIt() {
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            outbox.append(BookingCreated.TOPIC, "1", UUID.randomUUID(), "{}");
            status.setRollbackOnly();
        });

        assertThat(pending()).isZero();
    }

    @Test
    void theOutboxRefusesToWriteOutsideATransaction() {
        // outside a transaction the row would be committed on its own: exactly the dual write the outbox removes
        assertThatThrownBy(() -> outbox.append(BookingCreated.TOPIC, "1", UUID.randomUUID(), "{}"))
                .isInstanceOf(IllegalTransactionStateException.class);
    }

    // ---------- relaying to Kafka ----------

    @Test
    @SuppressWarnings("unchecked")
    void theRelaySendsPendingMessagesInOrderAndMarksThemPublished() {
        UUID first = append("1");
        UUID second = append("2");
        KafkaTemplate<String, String> kafka = kafka(key -> CompletableFuture.completedFuture(null));
        OutboxRelay relay = relay(kafka);

        assertThat(relay.publishPending()).isEqualTo(2);

        var order = org.mockito.Mockito.inOrder(kafka);
        order.verify(kafka).send(BookingCreated.TOPIC, "1", "{\"n\":\"1\"}");
        order.verify(kafka).send(BookingCreated.TOPIC, "2", "{\"n\":\"2\"}");
        assertThat(publishedAt(first)).isEqualTo(NOW);
        assertThat(publishedAt(second)).isEqualTo(NOW);

        assertThat(relay.publishPending()).as("nothing left to send").isZero();
        verify(kafka, org.mockito.Mockito.times(2)).send(anyString(), anyString(), anyString());
    }

    @Test
    @SuppressWarnings("unchecked")
    void whenKafkaIsDownTheMessageStaysPendingAndIsSentOnTheNextRun() {
        UUID id = append("1");
        append("2");
        KafkaTemplate<String, String> down = kafka(key -> CompletableFuture.failedFuture(new IllegalStateException("broker down")));

        assertThat(relay(down).publishPending()).isZero();

        Map<String, Object> row = jdbc.queryForMap("select * from outbox where message_id = ?", id);
        assertThat(row.get("published_at")).isNull();
        assertThat(row.get("attempts")).isEqualTo(1);
        assertThat((String) row.get("last_error")).contains("broker down");
        // the batch stops at the first failure: the second message is not sent ahead of the first one
        verify(down, never()).send(BookingCreated.TOPIC, "2", "{\"n\":\"2\"}");

        assertThat(relay(kafka(key -> CompletableFuture.completedFuture(null))).publishPending()).isEqualTo(2);
        assertThat(pending()).isZero();
    }

    @Test
    void aSendThatThrowsAtOnceIsAFailureToo() {
        UUID id = append("1");
        KafkaTemplate<String, String> blocked = kafka(key -> {
            throw new org.springframework.kafka.KafkaException("max.block.ms elapsed");
        });

        assertThat(relay(blocked).publishPending()).isZero();

        assertThat(jdbc.queryForObject("select attempts from outbox where message_id = ?", Integer.class, id))
                .isEqualTo(1);
    }

    @Test
    void twoRelaysRunningAtOnceSendEveryMessageExactlyOnce() throws Exception {
        int messages = 40;
        for (int i = 0; i < messages; i++) {
            append(Integer.toString(i));
        }
        List<String> sent = Collections.synchronizedList(new ArrayList<>());
        KafkaTemplate<String, String> slow = kafka(key -> {
            sent.add(key);
            sleep(5);   // keeps both relays inside their batches at the same time
            return CompletableFuture.completedFuture(null);
        });
        OutboxRelay one = relay(slow, 10);
        OutboxRelay two = relay(slow, 10);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch go = new CountDownLatch(1);
            List<Future<Integer>> runs = new ArrayList<>();
            for (OutboxRelay relay : List.of(one, two)) {
                runs.add(pool.submit(() -> {
                    go.await();
                    int total = 0;
                    for (int n; (n = relay.publishPending()) > 0; ) {
                        total += n;
                    }
                    return total;
                }));
            }
            go.countDown();
            int total = 0;
            for (Future<Integer> run : runs) {
                total += run.get(60, TimeUnit.SECONDS);
            }
            assertThat(total).isEqualTo(messages);
        } finally {
            pool.shutdownNow();
        }

        Map<String, Long> timesSent = sent.stream()
                .collect(Collectors.groupingBy(Function.identity(), Collectors.counting()));
        assertThat(timesSent).hasSize(messages).allSatisfy((key, times) -> assertThat(times).isEqualTo(1L));
        assertThat(pending()).isZero();
    }

    // ---------- housekeeping ----------

    @Test
    void cleanupRemovesOnlyPublishedMessagesOlderThanTheRetention() {
        UUID old = append("old");
        UUID recent = append("recent");
        UUID stuck = append("stuck");
        jdbc.update("update outbox set published_at = ? where message_id = ?",
                java.sql.Timestamp.from(NOW.minus(8, ChronoUnit.DAYS)), old);
        jdbc.update("update outbox set published_at = ? where message_id = ?",
                java.sql.Timestamp.from(NOW.minus(1, ChronoUnit.DAYS)), recent);
        // stuck: never published, however old; it must not be lost
        jdbc.update("update outbox set created_at = ? where message_id = ?",
                java.sql.Timestamp.from(NOW.minus(30, ChronoUnit.DAYS)), stuck);

        assertThat(relay(kafka(key -> CompletableFuture.completedFuture(null))).removePublished(Duration.ofDays(7)))
                .isEqualTo(1);

        assertThat(jdbc.queryForList("select message_id from outbox", UUID.class))
                .containsExactlyInAnyOrder(recent, stuck);
    }

    @Test
    void theNumberOfPendingMessagesIsAMetric() {
        append("1");
        append("2");

        assertThat(meters.get("outbox.pending").gauge().value()).isEqualTo(2.0);
    }

    // ---------- helpers ----------

    private static final Instant NOW = Instant.parse("2030-01-01T10:00:00Z");

    private UUID append(String key) {
        UUID id = UUID.randomUUID();
        new TransactionTemplate(transactionManager).executeWithoutResult(status ->
                outbox.append(BookingCreated.TOPIC, key, id, "{\"n\":\"" + key + "\"}"));
        return id;
    }

    private OutboxRelay relay(KafkaTemplate<String, String> kafka) {
        return relay(kafka, 100);
    }

    private OutboxRelay relay(KafkaTemplate<String, String> kafka, int batchSize) {
        return new OutboxRelay(jdbc, transactionManager, kafka,
                new OutboxProperties(batchSize, Duration.ofSeconds(5), Duration.ofDays(7)),
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @SuppressWarnings("unchecked")
    private static KafkaTemplate<String, String> kafka(
            Function<String, CompletableFuture<SendResult<String, String>>> send) {
        KafkaTemplate<String, String> kafka = mock(KafkaTemplate.class);
        when(kafka.send(anyString(), anyString(), anyString()))
                .thenAnswer(call -> send.apply(call.getArgument(1)));
        return kafka;
    }

    private long pending() {
        return jdbc.queryForObject("select count(*) from outbox where published_at is null", Long.class);
    }

    private Instant publishedAt(UUID id) {
        return jdbc.queryForObject("select published_at from outbox where message_id = ?",
                java.sql.Timestamp.class, id).toInstant();
    }

    private long newEvent() {
        Event event = events.create(new EventRequest("Outbox", null, Instant.now().plus(30, ChronoUnit.DAYS), 5), 1L);
        return event.getId();
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
