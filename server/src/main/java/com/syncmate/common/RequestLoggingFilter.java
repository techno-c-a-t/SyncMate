package com.syncmate.common;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestLoggingFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(RequestLoggingFilter.class);
    private static final String REQ_ID_KEY = "reqId";
    private static final String REQUEST_ID_HEADER = "X-Request-Id";

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String reqId = UUID.randomUUID().toString().substring(0, 8);
        MDC.put(REQ_ID_KEY, reqId);
        response.setHeader(REQUEST_ID_HEADER, reqId);

        long startMs = System.currentTimeMillis();
        try {
            filterChain.doFilter(request, response);
        } finally {
            long durationMs = System.currentTimeMillis() - startMs;
            int status = response.getStatus();
            String method = request.getMethod();
            String uri = request.getRequestURI();
            String clientIp = extractClientIp(request);

            if (status >= 500) {
                log.error("HTTP {} {} -> {} ({} ms) [ip={}]", method, uri, status, durationMs, clientIp);
            } else if (status >= 400) {
                log.warn("HTTP {} {} -> {} ({} ms) [ip={}]", method, uri, status, durationMs, clientIp);
            } else {
                log.info("HTTP {} {} -> {} ({} ms) [ip={}]", method, uri, status, durationMs, clientIp);
            }

            MDC.remove(REQ_ID_KEY);
        }
    }

    private String extractClientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            int commaIdx = forwarded.indexOf(',');
            return (commaIdx > 0 ? forwarded.substring(0, commaIdx) : forwarded).trim();
        }
        return request.getRemoteAddr();
    }
}
