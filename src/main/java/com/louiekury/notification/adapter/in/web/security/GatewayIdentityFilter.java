package com.louiekury.notification.adapter.in.web.security;

import java.io.IOException;
import java.security.Principal;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.web.filter.OncePerRequestFilter;

final class GatewayIdentityFilter extends OncePerRequestFilter {

    private final GatewayIdentityVerifier verifier;

    GatewayIdentityFilter(GatewayIdentityVerifier verifier) {
        this.verifier = verifier;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain chain
    ) throws ServletException, IOException {
        Principal principal = verifier.verify(
                singleHeader(request, "X-Account-Id"),
                singleHeader(request, "X-Internal-Token")
        ).<Principal>map(accountId -> accountId::toString).orElse(null);

        chain.doFilter(new HttpServletRequestWrapper(request) {
            @Override
            public Principal getUserPrincipal() {
                return principal;
            }

            @Override
            public String getRemoteUser() {
                return principal == null ? null : principal.getName();
            }
        }, response);
    }

    private static String singleHeader(HttpServletRequest request, String name) {
        var values = request.getHeaders(name);
        if (values == null || !values.hasMoreElements()) {
            return null;
        }
        String value = values.nextElement();
        return values.hasMoreElements() ? null : value;
    }
}
