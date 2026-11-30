package org.example.ordertriage.exception;

import jakarta.servlet.http.HttpServletRequest;
import org.example.ordertriage.controller.TriageController;
import org.example.ordertriage.dto.TriageError;
import org.example.ordertriage.dto.TriageError.Code;
import org.example.ordertriage.trace.TriageTrace;
import org.springframework.http.HttpStatus;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(assignableTypes = TriageController.class)
class TriageErrorHandler {

    @ExceptionHandler(InvalidTriageRequestException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    TriageError invalidRequest(InvalidTriageRequestException error, HttpServletRequest request) {
        return error(request, Code.INVALID_REQUEST, error.getMessage());
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    TriageError malformedJson(HttpServletRequest request) {
        return error(request, Code.INVALID_REQUEST, "Очікується коректний JSON.");
    }

    @ExceptionHandler(DependencyUnavailableException.class)
    @ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
    TriageError dependencyUnavailable(HttpServletRequest request) {
        return error(request, Code.DEPENDENCY_UNAVAILABLE, "Сервіс обробки тікетів тимчасово недоступний.");
    }

    private TriageError error(HttpServletRequest request, Code code, String message) {
        var trace = (TriageTrace) request.getAttribute(TriageTrace.REQUEST_ATTRIBUTE);
        trace.setErrorCode(code);
        return new TriageError(code, message, trace.id());
    }
}
