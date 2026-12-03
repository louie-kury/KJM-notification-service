package com.louiekury.notification;

import jakarta.servlet.Filter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import java.security.Principal;
import org.springframework.context.annotation.Bean;

class InboxTestPrincipalConfiguration {

    static final String PRINCIPAL_HEADER = "X-Notification-Test-Principal";

    @Bean
    Filter inboxTestPrincipalFilter() {
        return (request, response, chain) -> {
            HttpServletRequest httpRequest = (HttpServletRequest) request;
            String subject = httpRequest.getHeader(PRINCIPAL_HEADER);
            if (subject == null) {
                chain.doFilter(request, response);
                return;
            }

            chain.doFilter(new HttpServletRequestWrapper(httpRequest) {
                @Override
                public Principal getUserPrincipal() {
                    return () -> subject;
                }
            }, response);
        };
    }
}
