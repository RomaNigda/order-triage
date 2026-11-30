package org.example.ordertriage.dto;

import java.util.regex.Pattern;

import org.example.ordertriage.exception.InvalidTriageRequestException;

import tools.jackson.databind.JsonNode;

public record TriageRequest(String ticketId, String message) {

    private static final Pattern TICKET_ID = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._:-]{0,63}");
    // Match the ECMAScript definition of whitespace used by the JSON Schema.
    private static final Pattern NON_WHITESPACE = Pattern.compile("[^\\p{Z}\\t\\n\\r\\f\\x0B\\x{FEFF}]");
    private static final int MAX_MESSAGE_LENGTH = 2000;

    public static TriageRequest fromJson(JsonNode body) {
        if (!body.isObject() || body.size() != 2) {
            throw new InvalidTriageRequestException("Запит має містити лише поля ticketId і message.");
        }

        var ticketId = body.path("ticketId");
        if (!ticketId.isString() || !TICKET_ID.matcher(ticketId.stringValue()).matches()) {
            throw new InvalidTriageRequestException(
                    "Поле ticketId має бути рядком від 1 до 64 символів у допустимому форматі.");
        }

        var messageNode = body.path("message");
        if (!messageNode.isString()) {
            throw new InvalidTriageRequestException("Поле message має бути рядком.");
        }
        String message = messageNode.stringValue();
        if (message.codePointCount(0, message.length()) > MAX_MESSAGE_LENGTH
                || !NON_WHITESPACE.matcher(message).find()) {
            throw new InvalidTriageRequestException("Поле message має містити текст довжиною до 2000 символів.");
        }

        return new TriageRequest(ticketId.stringValue(), message);
    }
}
