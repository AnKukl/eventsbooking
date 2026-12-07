package com.example.eventsbooking.booking;

import com.example.eventsbooking.event.Event;
import com.example.eventsbooking.event.EventFullException;
import com.example.eventsbooking.event.EventRepository;
import com.example.eventsbooking.event.EventRequest;
import com.example.eventsbooking.event.EventService;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestConstructor;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * 50 people book the same event with 10 seats at the same moment: exactly 10 get a seat and every other one is told
 * the event is full. A request must never fail with "retry" while seats are still free, and the counters must agree.
 */
@SpringBootTest(properties = {
        "spring.flyway.enabled=true",
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.jpa.properties.hibernate.boot.allow_jdbc_metadata_access=true"
})
@AutoConfigureMockMvc
@Testcontainers
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
class BookingCapacityUnderLoadIntegrationTest {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17");

    private static final int SEATS = 10;
    private static final int PEOPLE = 50;

    private final EventService events;
    private final EventRepository eventRepository;
    private final BookingService bookings;
    private final JdbcTemplate jdbc;
    private final MockMvc mockMvc;

    BookingCapacityUnderLoadIntegrationTest(EventService events, EventRepository eventRepository,
            BookingService bookings, JdbcTemplate jdbc, MockMvc mockMvc) {
        this.events = events;
        this.eventRepository = eventRepository;
        this.bookings = bookings;
        this.jdbc = jdbc;
        this.mockMvc = mockMvc;
    }

    @Test
    void fiftyParallelBookingsOfTenSeatsGiveExactlyTenAndFortyEventIsFull() throws Exception {
        long eventId = newEvent();

        List<Callable<Object>> tasks = new ArrayList<>();
        for (long user = 1; user <= PEOPLE; user++) {
            long userId = user;
            tasks.add(() -> bookings.book(eventId, userId));
        }
        List<Object> results = runAtOnce(tasks);

        Map<String, Long> outcomes = results.stream()
                .collect(Collectors.groupingBy(result -> result.getClass().getSimpleName(), Collectors.counting()));
        assertThat(outcomes).as("what the 50 requests got").containsExactlyInAnyOrderEntriesOf(Map.of(
                Booking.class.getSimpleName(), (long) SEATS,
                EventFullException.class.getSimpleName(), (long) (PEOPLE - SEATS)));
        assertSeatsAgree(eventId);
    }

    @Test
    void overHttpTenAre201AndFortyAre409EventIsFull() throws Exception {
        long eventId = newEvent();
        String body = "{\"eventId\":" + eventId + ",\"seats\":1}";

        List<Callable<MvcResult>> tasks = new ArrayList<>();
        for (long user = 1; user <= PEOPLE; user++) {
            String userId = Long.toString(user);
            tasks.add(() -> mockMvc.perform(post("/api/bookings").with(user(userId).roles("USER"))
                    .contentType(MediaType.APPLICATION_JSON).content(body)).andReturn());
        }
        List<MvcResult> responses = runAtOnce(tasks);

        Map<String, Long> outcomes = responses.stream().collect(Collectors.groupingBy(response -> {
            int status = response.getResponse().getStatus();
            return status == 201 ? "201" : status + " " + code(response);
        }, Collectors.counting()));
        assertThat(outcomes).as("statuses of the 50 responses").containsExactlyInAnyOrderEntriesOf(Map.of(
                "201", (long) SEATS,
                "409 EVENT_IS_FULL", (long) (PEOPLE - SEATS)));
        assertSeatsAgree(eventId);
    }

    /** The counter on the event, the bookings in the table and the capacity tell the same story. */
    private void assertSeatsAgree(long eventId) {
        Event event = eventRepository.findById(eventId).orElseThrow();
        Integer rows = jdbc.queryForObject(
                "select count(*) from bookings where event_id = ? and status in ('HOLD', 'CONFIRMED')", Integer.class, eventId);
        Integer seats = jdbc.queryForObject(
                "select coalesce(sum(seats), 0) from bookings where event_id = ? and status in ('HOLD', 'CONFIRMED')",
                Integer.class, eventId);
        assertThat(rows).as("active bookings").isEqualTo(SEATS);
        assertThat(seats).as("seats in active bookings").isEqualTo(SEATS);
        assertThat(event.getBookedCount()).as("booked_count").isEqualTo(SEATS);
    }

    private static String code(MvcResult response) {
        String json = new String(response.getResponse().getContentAsByteArray(), java.nio.charset.StandardCharsets.UTF_8);
        java.util.regex.Matcher code = java.util.regex.Pattern.compile("\"code\"\\s*:\\s*\"([A-Z_]+)\"").matcher(json);
        return code.find() ? code.group(1) : json;
    }

    private long newEvent() {
        return events.create(new EventRequest("Rush", null, Instant.now().plus(30, ChronoUnit.DAYS), SEATS), 1L)
                .getId();
    }

    /**
     * Every task waits at the same gate and all start together; returns each result, or the exception a task threw.
     */
    @SuppressWarnings("unchecked")
    private static <T> List<T> runAtOnce(List<? extends Callable<?>> tasks) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(tasks.size());
        try {
            CountDownLatch ready = new CountDownLatch(tasks.size());
            CountDownLatch go = new CountDownLatch(1);
            List<Future<Object>> futures = new ArrayList<>();
            for (Callable<?> task : tasks) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    go.await();
                    return task.call();
                }));
            }
            assertThat(ready.await(30, TimeUnit.SECONDS)).as("all threads ready").isTrue();
            go.countDown();
            List<Object> results = new ArrayList<>();
            for (Future<Object> future : futures) {
                try {
                    results.add(future.get(120, TimeUnit.SECONDS));
                } catch (ExecutionException e) {
                    results.add(e.getCause());
                }
            }
            return (List<T>) results;
        } finally {
            pool.shutdownNow();
        }
    }
}
