package com.louiekury.notification.adapter.in.web.security;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;

public final class GatewayTestToken {

    private static final byte[] SIGNING_KEY = newKey(32);
    public static final String ENCODED_SECRET = Base64.getEncoder().encodeToString(SIGNING_KEY);

    private GatewayTestToken() {
    }

    public static String forAccount(String accountId) {
        return sign(claims(accountId, Instant.now()).build());
    }

    public static String forAccountUntil(String accountId, Instant expiresAt) {
        return sign(claims(accountId, Instant.now()).expirationTime(Date.from(expiresAt)).build());
    }

    static JWTClaimsSet.Builder claims(String accountId, Instant issuedAt) {
        return new JWTClaimsSet.Builder()
            .issuer("gateway")
            .audience("notification-service")
            .subject(accountId)
            .claim("accountId", accountId)
            .issueTime(Date.from(issuedAt))
            .expirationTime(Date.from(issuedAt.plusSeconds(60)));
    }

    static String sign(JWTClaimsSet claims) {
        return sign(claims, SIGNING_KEY, JWSAlgorithm.HS256);
    }

    static String signWithOtherKey(JWTClaimsSet claims) {
        return sign(claims, newKey(32), JWSAlgorithm.HS256);
    }

    static String sign(JWTClaimsSet claims, byte[] key, JWSAlgorithm algorithm) {
        SignedJWT token = new SignedJWT(new JWSHeader(algorithm), claims);
        try {
            token.sign(new MACSigner(key));
            return token.serialize();
        } catch (JOSEException exception) {
            throw new IllegalStateException("Failed to sign the test JWT", exception);
        }
    }

    static byte[] newKey(int keyLength) {
        byte[] key = new byte[keyLength];
        new SecureRandom().nextBytes(key);
        return key;
    }
}
