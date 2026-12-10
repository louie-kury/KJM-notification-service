package com.louiekury.notification.adapter.in.web;

import java.io.IOException;
import java.util.function.BooleanSupplier;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpServletResponseWrapper;

import org.springframework.web.filter.OncePerRequestFilter;

final class NotificationStreamCommitFilter extends OncePerRequestFilter {

    private static final ThreadLocal<BooleanSupplier> OPENING = new ThreadLocal<>();

    static void flushHeaders(HttpServletResponse response, BooleanSupplier claimCommit) throws IOException {
        OPENING.set(claimCommit);
        try {
            response.flushBuffer();
        } finally {
            OPENING.remove();
        }
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        chain.doFilter(request, new HttpServletResponseWrapper(response) {
            @Override
            public void flushBuffer() throws IOException {
                // Only the opening writer has a guard. Error dispatches use the normal response.
                BooleanSupplier opening = OPENING.get();
                if (opening == null || opening.getAsBoolean()) {
                    super.flushBuffer();
                }
            }
        });
    }
}
