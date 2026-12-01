package com.example.eventsbooking.event;

/** "isFree" and the price contradict each other: a free event costs 0, one that is not free costs more (HTTP 400). */
public class FreeEventPriceException extends RuntimeException {

    public static final String CODE = "FREE_EVENT_PRICE";

    public FreeEventPriceException(String detail) {
        super(detail);
    }
}
