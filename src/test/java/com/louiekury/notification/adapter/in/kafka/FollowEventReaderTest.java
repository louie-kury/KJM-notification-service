package com.louiekury.notification.adapter.in.kafka;

import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FollowEventReaderTest {

    private static final String EVENT = "91bc0662-968e-46de-b66e-359ae1bc9e72";
    private static final String ACTOR = "7bc53a13-1847-4aaa-9777-810fab250b80";
    private static final String RECIPIENT = "4e7889a8-2951-4059-93c4-361bebb59566";
    private static final String BODY = """
        {"eventId":"%s","eventType":"member.follow.followed","aggregateUuid":"%s",
         "occurredAt":"2026-12-11T01:00:00Z","payload":{"followerUuid":"%s","followingUuid":"%s"}}
        """.formatted(EVENT, ACTOR, ACTOR, RECIPIENT);

    private final FollowEventReader reader = new FollowEventReader(JsonMapper.builder().build());

    @Test
    @DisplayName("팔로우 이벤트에서 행위자와 수신자를 구분하고 언팔로우는 생성 대상에서 제외한다")
    void distinguishesFollowAndUnfollow() {
        var event = reader.read(ACTOR.getBytes(UTF_8), BODY.getBytes(UTF_8));
        assertEquals(UUID.fromString(EVENT), event.eventId());
        assertEquals(UUID.fromString(ACTOR), event.followerUuid());
        assertEquals(UUID.fromString(RECIPIENT), event.followingUuid());
        assertTrue(event.followed());
        assertFalse(reader.read(ACTOR.getBytes(UTF_8), BODY.replace("followed", "unfollowed").getBytes(UTF_8))
            .followed());
    }

    @ParameterizedTest
    @ValueSource(strings = {"eventId", "aggregateUuid", "followerUuid", "followingUuid"})
    @DisplayName("필수 UUID가 누락되거나 형식이 잘못되면 거부한다")
    void rejectsMissingAndMalformedIdentifiers(String field) {
        String prefix = "\"" + field + "\":\"";
        reject(BODY.replace(prefix, "\"other\":\""));
        reject(BODY.replaceFirst(prefix + "[^\"]+", prefix + "1-1-1-1-1"));
        reject(BODY.replaceFirst(prefix + "[^\"]+\"", "\"" + field + "\":null"));
    }

    @Test
    @DisplayName("Kafka 키와 aggregateUuid, 팔로워가 모두 같아야 한다")
    void rejectsMissingOrMismatchedRouting() {
        assertThrows(InvalidFollowEventException.class, () -> reader.read(null, BODY.getBytes(UTF_8)));
        assertThrows(InvalidFollowEventException.class,
            () -> reader.read(RECIPIENT.getBytes(UTF_8), BODY.getBytes(UTF_8)));
        reject(BODY.replaceFirst(ACTOR, RECIPIENT));
        reject(BODY.replace("\"followerUuid\":\"" + ACTOR, "\"followerUuid\":\"" + RECIPIENT));
    }

    @Test
    @DisplayName("빈 본문과 잘못된 JSON, 알 수 없는 이벤트를 거부한다")
    void rejectsEmptyAndUnsupportedMessages() {
        assertThrows(InvalidFollowEventException.class, () -> reader.read(ACTOR.getBytes(UTF_8), null));
        reject("");
        reject("{");
        reject("null");
        reject(BODY.replace("member.follow.followed", "member.profile.withdrawn"));
    }

    private void reject(String body) {
        assertThrows(InvalidFollowEventException.class,
            () -> reader.read(ACTOR.getBytes(UTF_8), body.getBytes(UTF_8)));
    }
}
