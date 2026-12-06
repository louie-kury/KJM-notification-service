package com.louiekury.notification.adapter.in.web.security;

import java.security.Principal;
import java.time.Instant;
import java.util.UUID;

public record GatewayIdentity(UUID accountId, Instant expiresAt) implements Principal {

    @Override
    public String getName() {
        return accountId.toString();
    }
}
