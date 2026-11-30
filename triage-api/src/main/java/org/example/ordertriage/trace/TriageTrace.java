package org.example.ordertriage.trace;

import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.example.ordertriage.dto.TriageError;
import org.example.ordertriage.model.TriageCategory;

public final class TriageTrace {

    public static final String REQUEST_ATTRIBUTE = "triageTrace";
    public static final String RESPONSE_HEADER = "X-Trace-Id";

    private final UUID id = UUID.randomUUID();
    private final long startedAt = System.nanoTime();
    private final AtomicInteger toolCalls = new AtomicInteger();
    private String ticketId;
    private TriageCategory category;
    private TriageError.Code errorCode;

    public UUID id() {
        return id;
    }

    public String ticketId() {
        return ticketId;
    }

    public void setTicketId(String ticketId) {
        this.ticketId = ticketId;
    }

    public TriageCategory category() {
        return category;
    }

    public void setCategory(TriageCategory category) {
        this.category = category;
    }

    public TriageError.Code errorCode() {
        return errorCode;
    }

    public void setErrorCode(TriageError.Code errorCode) {
        this.errorCode = errorCode;
    }

    public void recordToolCall() {
        toolCalls.incrementAndGet();
    }

    public int toolCalls() {
        return toolCalls.get();
    }

    public long durationMs() {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt);
    }
}
