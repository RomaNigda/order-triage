package org.example.ordertriage.dto;

import java.util.UUID;

import org.example.ordertriage.model.NextAction;
import org.example.ordertriage.model.TriageCategory;

public record TriageResponse(
        String ticketId,
        String orderId,
        TriageCategory category,
        String reason,
        NextAction nextAction,
        UUID traceId) {
}
