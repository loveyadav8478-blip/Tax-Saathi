package com.localinvoice.clients;

/** One client's month, such as "2026-12". */
public record FilingPeriod(long id, String period, Status status) {

    public enum Status {
        OPEN,
        LOCKED
    }
}
