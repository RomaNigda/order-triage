package org.example.ordertriage.trace;

import java.util.UUID;

public final class TriageTrace {

    public static final String REQUEST_ATTRIBUTE = "triageTrace";
    public static final String RESPONSE_HEADER = "X-Trace-Id";

    private final UUID id = UUID.randomUUID();

    public UUID id() {
        return id;
    }
}
