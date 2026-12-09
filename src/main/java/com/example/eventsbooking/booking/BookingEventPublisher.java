package com.example.eventsbooking.booking;

import com.example.eventsbooking.outbox.Outbox;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.util.UUID;

/**
 * Announces {@link BookingCreated} through the transactional outbox. {@link BookingService} calls it inside the
 * confirmation transaction: the message is committed together with the confirmed booking, or rolled back with it,
 * and {@code OutboxRelay} sends it to Kafka afterwards. A crash between the commit and the send no longer loses the
 * message (decision 021).
 *
 * <p>A failed write is not swallowed: it fails the confirmation, which is then rolled back, instead of committing a
 * confirmed booking that nobody will hear about.
 */
@Component
public class BookingEventPublisher {

    private final Outbox outbox;
    private final JsonMapper mapper;
    private final Clock clock;

    public BookingEventPublisher(Outbox outbox, JsonMapper mapper, Clock clock) {
        this.outbox = outbox;
        this.mapper = mapper;
        this.clock = clock;
    }

    public void publish(Booking booking) {
        BookingCreated event = new BookingCreated(UUID.randomUUID(), booking.getId(), booking.getEventId(),
                booking.getUserId(), clock.instant());
        // key = bookingId: messages of one booking stay ordered within a partition
        outbox.append(BookingCreated.TOPIC, String.valueOf(event.bookingId()), event.eventId(),
                mapper.writeValueAsString(event));
    }
}
