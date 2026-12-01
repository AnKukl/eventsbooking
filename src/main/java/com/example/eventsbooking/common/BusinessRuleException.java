package com.example.eventsbooking.common;

/**
 * A request that is well formed but breaks a business rule (HTTP 422). {@code code} is stable for clients, so they
 * never parse the English title.
 */
public class BusinessRuleException extends RuntimeException {

    private final String code;
    private final String title;

    public BusinessRuleException(String code, String title, String detail) {
        super(detail);
        this.code = code;
        this.title = title;
    }

    public String getCode() {
        return code;
    }

    public String getTitle() {
        return title;
    }
}
