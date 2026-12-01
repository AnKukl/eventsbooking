package com.example.eventsbooking.map;

import com.example.eventsbooking.event.EventKind;
import com.example.eventsbooking.event.PlaceCategory;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;

/**
 * One point of the map. Nothing about seats or bookings: the map only shows where to go. {@code date} exists only for an
 * event; {@code imageUrl} is the cover (a /api/media/... path) or null.
 */
public record MapPointResponse(
        long id,
        EventKind kind,
        String title,
        PlaceCategory category,
        @JsonProperty("isFree") boolean isFree,
        double latitude,
        double longitude,
        String shortDescription,
        String imageUrl,
        @JsonInclude(JsonInclude.Include.NON_NULL) Instant date) {
}
