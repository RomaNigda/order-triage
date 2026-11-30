package org.example.ordertriage.filter;

import java.io.IOException;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.example.ordertriage.trace.TriageTrace;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
class TriageTraceFilter extends OncePerRequestFilter {

    private static final Logger LOG = LoggerFactory.getLogger(TriageTraceFilter.class);

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !HttpMethod.POST.matches(request.getMethod())
                || !request.getRequestURI().equals(request.getContextPath() + "/triage");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        var trace = new TriageTrace();
        request.setAttribute(TriageTrace.REQUEST_ATTRIBUTE, trace);
        response.setHeader(TriageTrace.RESPONSE_HEADER, trace.id().toString());
        try {
            chain.doFilter(request, response);
        }
        finally {
            var log = LOG.atInfo()
                    .addKeyValue("event", "triage_completed")
                    .addKeyValue("traceId", trace.id())
                    .addKeyValue("status", response.getStatus())
                    .addKeyValue("durationMs", trace.durationMs())
                    .addKeyValue("toolCalls", trace.toolCalls());
            if (trace.ticketId() != null) {
                log.addKeyValue("ticketId", trace.ticketId());
            }
            if (trace.category() != null) {
                log.addKeyValue("category", trace.category());
            }
            if (trace.errorCode() != null) {
                log.addKeyValue("errorCode", trace.errorCode());
            }
            log.log("Triage request completed");
        }
    }
}
