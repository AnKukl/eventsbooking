package com.example.eventsbooking.event;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;

public record EventResponse(
        Long id,
        String title,
        String description,
        String shortDescription,
        /* null for a place */
        Instant startsAt,
        /* null for a place */
        Integer capacity,
        int bookedCount,
        /* null for a place */
        Long organizerId,
        /* null for a place: it has no seats */
        SeatStatus seatStatus,
        @JsonProperty("isFavorite") boolean isFavorite,
        String venue,
        java.math.BigDecimal price,
        /* the first picture of the event (its cover), or null */
        String coverUrl,
        java.math.BigDecimal latitude,
        java.math.BigDecimal longitude,
        EventKind kind,
        @JsonProperty("isFree") boolean isFree,
        /* always set for a place, optional for an event */
        PlaceCategory category) {

    public static EventResponse from(Event event, boolean favorite, String coverUrl) {
        return new EventResponse(event.getId(), event.getTitle(), event.getDescription(),
                event.getShortDescription(), event.getStartsAt(), event.getCapacity(), event.getBookedCount(), event.getOrganizerId(),
                event.seatStatus(), favorite, event.getVenue(), event.getPrice(), coverUrl,
                event.getLatitude(), event.getLongitude(), event.getKind(), event.isFree(), event.getCategory());
    }
}
