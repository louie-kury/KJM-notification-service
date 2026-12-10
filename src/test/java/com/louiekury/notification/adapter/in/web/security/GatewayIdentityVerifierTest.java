package com.louiekury.notification.adapter.in.web.security;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jwt.JWTClaimsSet;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GatewayIdentityVerifierTest {

    private static final Instant NOW = Instant.parse("2026-12-03T00:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    private static final String ACCOUNT = "113201b3-9cf9-49ba-a07d-8a06369939e7";
    private static final String OTHER = "6be90e6a-b6b5-4d38-9265-49f0b13b1d90";

    private final GatewayIdentityVerifier verifier =
        new GatewayIdentityVerifier(GatewayTestToken.RAW_SECRET, CLOCK);

    @Test
    @DisplayName("지정된 수명 안에 서명된 내부 토큰에서 계정 UUID를 반환한다")
    void acceptsSignedAccountIdentity() {
        String token = GatewayTestToken.sign(claims().build());

        var identity = verifier.verify(ACCOUNT, token).orElseThrow();
        assertEquals(UUID.fromString(ACCOUNT), identity.accountId());
        assertEquals(NOW.plusSeconds(60), identity.expiresAt());
    }

    @ParameterizedTest(name = "{0}바이트 키의 {1} 서명")
    @MethodSource("supportedSigningKeys")
    @DisplayName("Gateway 키 길이에 맞는 HMAC 서명에서 계정 UUID를 반환한다")
    void acceptsGatewaySignatureAtKeyLengthBoundaries(int keyLength, JWSAlgorithm algorithm) {
        String secret = "a".repeat(keyLength);
        var verifier = new GatewayIdentityVerifier(secret, CLOCK);
        String token = GatewayTestToken.sign(claims().build(), secret.getBytes(StandardCharsets.UTF_8), algorithm);

        var identity = verifier.verify(ACCOUNT, token).orElseThrow();
        assertEquals(UUID.fromString(ACCOUNT), identity.accountId());
    }

    static List<Arguments> supportedSigningKeys() {
        return List.of(
            Arguments.of(32, JWSAlgorithm.HS256),
            Arguments.of(47, JWSAlgorithm.HS256),
            Arguments.of(48, JWSAlgorithm.HS384),
            Arguments.of(63, JWSAlgorithm.HS384),
            Arguments.of(64, JWSAlgorithm.HS512),
            Arguments.of(88, JWSAlgorithm.HS512)
        );
    }

    @Test
    @DisplayName("멀티바이트 문자와 앞뒤 공백을 포함한 원문의 UTF-8 바이트로 검증한다")
    void acceptsExactUtf8BytesOfConfiguredSecret() {
        String secret = "  " + "가".repeat(15) + " ";
        var verifier = new GatewayIdentityVerifier(secret, CLOCK);
        String token = GatewayTestToken.sign(
            claims().build(),
            secret.getBytes(StandardCharsets.UTF_8),
            JWSAlgorithm.HS384
        );

        var identity = verifier.verify(ACCOUNT, token).orElseThrow();
        assertEquals(UUID.fromString(ACCOUNT), identity.accountId());
    }

    @Test
    @DisplayName("같은 키의 Base64 저장값을 사용하면 원문으로 서명한 토큰을 거부한다")
    void rejectsTokenWhenConfiguredWithLegacyBase64Secret() {
        String encodedSecret = Base64.getEncoder().encodeToString(
            GatewayTestToken.RAW_SECRET.getBytes(StandardCharsets.UTF_8)
        );
        var verifier = new GatewayIdentityVerifier(encodedSecret, CLOCK);
        String token = GatewayTestToken.sign(claims().build());

        assertTrue(verifier.verify(ACCOUNT, token).isEmpty());
    }

    @Test
    @DisplayName("88바이트 키가 같아도 HS256 또는 HS384로 서명한 토큰은 거부한다")
    void rejectsOtherAlgorithmsForAn88ByteKey() {
        String secret = "a".repeat(88);
        byte[] key = secret.getBytes(StandardCharsets.UTF_8);
        var verifier = new GatewayIdentityVerifier(secret, CLOCK);
        JWTClaimsSet validClaims = claims().build();

        assertAll(
            () -> assertTrue(verifier.verify(ACCOUNT, GatewayTestToken.sign(validClaims, key, JWSAlgorithm.HS256))
                .isEmpty()),
            () -> assertTrue(verifier.verify(ACCOUNT, GatewayTestToken.sign(validClaims, key, JWSAlgorithm.HS384))
                .isEmpty())
        );
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidClaims")
    @DisplayName("서명이 유효해도 대상과 계정 또는 유효 시간 조건이 맞지 않으면 거부한다")
    void rejectsInvalidSignedClaims(String description, JWTClaimsSet claims) {
        assertTrue(verifier.verify(ACCOUNT, GatewayTestToken.sign(claims)).isEmpty(), description);
    }

    static List<Arguments> invalidClaims() {
        return List.of(
            Arguments.of("발급자 불일치", claims().issuer("auth").build()),
            Arguments.of("발급자 누락", claims().issuer(null).build()),
            Arguments.of("대상 불일치", claims().audience("media-service").build()),
            Arguments.of("여러 대상", claims().audience(List.of("notification-service", "media-service")).build()),
            Arguments.of("다른 주체", claims().subject(OTHER).build()),
            Arguments.of("다른 계정 클레임", claims().claim("accountId", OTHER).build()),
            Arguments.of("계정 클레임 누락", claims().claim("accountId", null).build()),
            Arguments.of("발급 시간 누락", claims().issueTime(null).build()),
            Arguments.of("만료 시간 누락", claims().expirationTime(null).build()),
            Arguments.of("만료 시각 도달", GatewayTestToken.claims(ACCOUNT, NOW.minusSeconds(60)).build()),
            Arguments.of("수명 초과", claims().expirationTime(Date.from(NOW.plusSeconds(61))).build()),
            Arguments.of("미래 발급", GatewayTestToken.claims(ACCOUNT, NOW.plusSeconds(6)).build()),
            Arguments.of("사용 개시 전", claims().notBeforeTime(Date.from(NOW.plusSeconds(1))).build())
        );
    }

    @Test
    @DisplayName("키 설정이 비어 있거나 요청의 헤더와 서명이 유효하지 않으면 인증하지 않는다")
    void rejectsUnverifiedHeadersAndMissingKey() {
        JWTClaimsSet claims = claims().build();
        String valid = GatewayTestToken.sign(claims);

        assertAll(
            () -> assertTrue(new GatewayIdentityVerifier("", CLOCK).verify(ACCOUNT, valid).isEmpty()),
            () -> assertTrue(new GatewayIdentityVerifier(null, CLOCK).verify(ACCOUNT, valid).isEmpty()),
            () -> assertTrue(verifier.verify(ACCOUNT, GatewayTestToken.signWithOtherKey(claims)).isEmpty()),
            () -> assertTrue(verifier.verify(ACCOUNT, "invalid.jwt").isEmpty()),
            () -> assertTrue(verifier.verify(ACCOUNT, null).isEmpty()),
            () -> assertTrue(verifier.verify(null, valid).isEmpty()),
            () -> assertTrue(verifier.verify(OTHER, valid).isEmpty()),
            () -> assertTrue(verifier.verify(
                "1-1-1-1-1", GatewayTestToken.sign(GatewayTestToken.claims("1-1-1-1-1", NOW).build())
            ).isEmpty())
        );
    }

    @Test
    @DisplayName("설정한 원문이 UTF-8 32바이트 미만이면 초기화에 실패한다")
    void rejectsTooShortConfiguredKey() {
        assertAll(
            () -> assertThrows(
                IllegalArgumentException.class,
                () -> new GatewayIdentityVerifier("a".repeat(31), CLOCK)
            ),
            () -> assertThrows(
                IllegalArgumentException.class,
                () -> new GatewayIdentityVerifier("가".repeat(10) + "a", CLOCK)
            )
        );
    }

    private static JWTClaimsSet.Builder claims() {
        return GatewayTestToken.claims(ACCOUNT, NOW);
    }
}
