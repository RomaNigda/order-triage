package org.example.ordertriage.dto;

import java.util.UUID;

public record TriageError(Code code, String message, UUID traceId) {

    public enum Code {
        INVALID_REQUEST,
        DEPENDENCY_UNAVAILABLE
    }
}
