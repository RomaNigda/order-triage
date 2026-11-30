package org.example.ordertriage.exception;

import java.util.UUID;

import org.example.ordertriage.controller.TriageController;
import org.example.ordertriage.dto.TriageError;
import org.example.ordertriage.dto.TriageError.Code;
import org.springframework.http.HttpStatus;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(assignableTypes = TriageController.class)
class TriageErrorHandler {

    @ExceptionHandler(InvalidTriageRequestException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    TriageError invalidRequest(InvalidTriageRequestException error) {
        return new TriageError(Code.INVALID_REQUEST, error.getMessage(), UUID.randomUUID());
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    TriageError malformedJson() {
        return new TriageError(Code.INVALID_REQUEST, "Очікується коректний JSON.", UUID.randomUUID());
    }

    @ExceptionHandler(DependencyUnavailableException.class)
    @ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
    TriageError dependencyUnavailable() {
        return new TriageError(Code.DEPENDENCY_UNAVAILABLE,
                "Сервіс обробки тікетів тимчасово недоступний.", UUID.randomUUID());
    }
}
