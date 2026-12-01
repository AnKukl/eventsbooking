package com.example.eventsbooking.event;

import com.example.eventsbooking.common.BusinessRuleException;

/** A place is visited, not booked: there are no seats and no waitlist. */
public class PlaceNotBookableException extends BusinessRuleException {

    public PlaceNotBookableException(Long placeId) {
        super("PLACE_NOT_BOOKABLE", "Place not bookable",
                "Item " + placeId + " is a place: it is free to visit and cannot be booked");
    }
}
