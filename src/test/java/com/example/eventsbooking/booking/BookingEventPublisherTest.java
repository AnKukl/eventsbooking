package com.example.eventsbooking.booking;

import com.example.eventsbooking.outbox.Outbox;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/** BookingCreated goes to the outbox, never straight to Kafka: the relay sends it once the transaction commits. */
class BookingEventPublisherTest {

    private static final Instant NOW = Instant.parse("2030-01-01T10:00:00Z");

    private final JsonMapper mapper = JsonMapper.builder().build();
    private final Outbox outbox = mock(Outbox.class);
    private final BookingEventPublisher publisher =
            new BookingEventPublisher(outbox, mapper, Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    void writesBookingCreatedForTheBookingEventsTopicKeyedByBooking() throws Exception {
        publisher.publish(booking(100L, 5L, 7L));

        ArgumentCaptor<UUID> id = ArgumentCaptor.forClass(UUID.class);
        ArgumentCaptor<String> payload = ArgumentCaptor.forClass(String.class);
        verify(outbox).append(eq("booking-events"), eq("100"), id.capture(), payload.capture());

        JsonNode json = mapper.readTree(payload.getValue());
        assertThat(json.get("bookingId").asLong()).isEqualTo(100L);
        assertThat(json.get("targetEventId").asLong()).isEqualTo(5L);
        assertThat(json.get("userId").asLong()).isEqualTo(7L);
        assertThat(json.get("eventId").asString()).isEqualTo(id.getValue().toString());
        assertThat(json.get("occurredAt").asString()).isEqualTo("2030-01-01T10:00:00Z");
    }

    @Test
    void everyMessageGetsItsOwnId() {
        publisher.publish(booking(100L, 5L, 7L));
        publisher.publish(booking(100L, 5L, 7L));

        ArgumentCaptor<UUID> ids = ArgumentCaptor.forClass(UUID.class);
        verify(outbox, times(2)).append(anyString(), anyString(), ids.capture(), anyString());
        assertThat(ids.getAllValues().get(0)).isNotEqualTo(ids.getAllValues().get(1));
    }

    @Test
    void aFailedWriteFailsTheCaller() {
        // unlike a Kafka send after the commit, the outbox write is part of the confirmation: if it fails, the
        // confirmation must roll back instead of being committed without its message
        doThrow(new IllegalStateException("db down")).when(outbox).append(anyString(), anyString(), any(), anyString());

        assertThatThrownBy(() -> publisher.publish(booking(100L, 5L, 7L))).hasMessage("db down");
    }

    private static Booking booking(long id, long eventId, long userId) {
        Booking booking = new Booking(eventId, userId, 1, NOW, NOW.plusSeconds(600));
        ReflectionTestUtils.setField(booking, "id", id);
        return booking;
    }
}
