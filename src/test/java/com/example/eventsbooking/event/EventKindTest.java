package com.example.eventsbooking.event;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Places and free events: a place is always free and never bookable; "free" and a price above 0 exclude each other. */
class EventKindTest {

    private static final Instant LATER = Instant.parse("2031-05-01T18:00:00Z");

    @Test
    void aPlaceIsAPublishedFreePointWithACategoryAndNothingToBook() {
        Event place = Event.place("osm:node/7", "Punkt widokowy", PlaceCategory.VIEWPOINT,
                new BigDecimal("54.44"), new BigDecimal("18.56"), "Вид на залив.");

        assertThat(place.getKind()).isEqualTo(EventKind.PLACE);
        assertThat(place.isFree()).isTrue();
        assertThat(place.getPrice()).isNull();
        assertThat(place.getCategory()).isEqualTo(PlaceCategory.VIEWPOINT);
        assertThat(place.getStatus()).isEqualTo(EventStatus.PUBLISHED);
        assertThat(place.getStartsAt()).isNull();
        assertThat(place.getCapacity()).isNull();
        assertThat(place.isOwnedBy(1)).isFalse();
        assertThat(place.seatStatus()).isNull();
        assertThat(place.getSourceRef()).isEqualTo("osm:node/7");
        assertThat(place.getShortDescription()).isEqualTo("Вид на залив.");
    }

    @Test
    void aPlaceNeedsACategoryAndAPoint() {
        assertThatThrownBy(() -> Event.place("osm:node/8", "x", null, BigDecimal.ONE, BigDecimal.ONE, ""))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Event.place("osm:node/8", "x", PlaceCategory.FAIR, null, BigDecimal.ONE, ""))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aPlaceCannotBeBooked() {
        Event place = Event.place("osm:node/9", "Rynek", PlaceCategory.FAIR, BigDecimal.ONE, BigDecimal.ONE, "");

        assertThatThrownBy(() -> place.book(1))
                .isInstanceOf(PlaceNotBookableException.class);
    }

    @Test
    void anEventIsOwnedByItsOrganizerAndIsNotFreeUntilItsPriceIsZero() {
        Event event = Event.draft("Концерт", null, LATER, 10, 42);

        assertThat(event.getKind()).isEqualTo(EventKind.EVENT);
        assertThat(event.isOwnedBy(42)).isTrue();
        assertThat(event.isOwnedBy(43)).isFalse();
        assertThat(event.isFree()).isFalse();
        assertThat(event.getCategory()).isNull();
    }

    @Test
    void freeSetsThePriceToZeroAndAZeroPriceMakesTheEventFree() {
        Event free = Event.draft("Лекция", null, LATER, 10, 1);
        free.price(null, true);
        assertThat(free.isFree()).isTrue();
        assertThat(free.getPrice()).isEqualByComparingTo("0");

        Event zero = Event.draft("Лекция", null, LATER, 10, 1);
        zero.price(new BigDecimal("0.00"), null);
        assertThat(zero.isFree()).isTrue();

        Event paid = Event.draft("Концерт", null, LATER, 10, 1);
        paid.price(new BigDecimal("0.00"), null);
        paid.price(new BigDecimal("30.00"), null);
        assertThat(paid.isFree()).isFalse();
        assertThat(paid.getPrice()).isEqualByComparingTo("30");
    }

    @Test
    void freeWithAPriceAboveZeroIsRefused() {
        Event event = Event.draft("Концерт", null, LATER, 10, 1);

        assertThatThrownBy(() -> event.price(new BigDecimal("10.00"), true))
                .isInstanceOf(FreeEventPriceException.class);
        assertThat(event.isFree()).isFalse();
        assertThat(event.getPrice()).isNull();
    }

    @Test
    void aFreeEventBecomesPaidWithAPriceAboveZero() {
        Event event = Event.draft("Концерт", null, LATER, 10, 1);
        event.price(null, true);

        event.price(new BigDecimal("15.00"), false);

        assertThat(event.isFree()).isFalse();
        assertThat(event.getPrice()).isEqualByComparingTo("15");
    }

    @Test
    void notFreeWithAPriceOfZeroIsRefused() {
        Event event = Event.draft("Концерт", null, LATER, 10, 1);

        assertThatThrownBy(() -> event.price(new BigDecimal("0.00"), false))
                .isInstanceOf(FreeEventPriceException.class);
    }
}
