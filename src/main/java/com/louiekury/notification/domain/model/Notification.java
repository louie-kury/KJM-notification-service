package com.louiekury.notification.domain.model;

import java.time.LocalDateTime;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import lombok.Getter;

@Getter
public final class Notification {

    private final UUID notificationId;
    private final UUID eventId;
    private final UUID actorId;
    private final UUID recipientId;
    private final Type type;
    private final Target target;
    private final LocalDateTime createdAt;

    private Notification(
        UUID eventId,
        UUID actorId,
        UUID recipientId,
        Type type,
        Target target,
        LocalDateTime createdAt
    ) {
        this.notificationId = UUID.randomUUID();
        this.eventId = eventId;
        this.actorId = actorId;
        this.recipientId = recipientId;
        this.type = type;
        this.target = target;
        this.createdAt = createdAt;
    }

    public static Optional<Notification> createComment(
        UUID eventId,
        UUID postUuid,
        UUID commentAuthorUuid,
        UUID postAuthorUuid,
        LocalDateTime createdAt
    ) {
        return create(eventId, commentAuthorUuid, postAuthorUuid, Type.COMMENT, new Target(postUuid), createdAt);
    }

    public static Optional<Notification> createReply(
        UUID eventId,
        UUID postUuid,
        UUID commentAuthorUuid,
        UUID parentCommentAuthorUuid,
        LocalDateTime createdAt
    ) {
        return create(eventId, commentAuthorUuid, parentCommentAuthorUuid, Type.REPLY, new Target(postUuid), createdAt);
    }

    public static Optional<Notification> createFollow(
        UUID eventId,
        UUID actorUuid,
        UUID recipientUuid,
        LocalDateTime createdAt
    ) {
        return create(eventId, actorUuid, recipientUuid, Type.FOLLOW, null, createdAt);
    }

    public static Optional<Notification> createPostLike(
        UUID eventId,
        UUID actorUuid,
        UUID recipientUuid,
        UUID postUuid,
        LocalDateTime createdAt
    ) {
        return create(eventId, actorUuid, recipientUuid, Type.POST_LIKE, new Target(postUuid), createdAt);
    }

    public static Optional<Notification> createCommentLike(
        UUID eventId,
        UUID actorUuid,
        UUID recipientUuid,
        UUID postUuid,
        LocalDateTime createdAt
    ) {
        return create(eventId, actorUuid, recipientUuid, Type.COMMENT_LIKE, new Target(postUuid), createdAt);
    }

    private static Optional<Notification> create(
        UUID eventId,
        UUID actorId,
        UUID recipientId,
        Type type,
        Target target,
        LocalDateTime createdAt
    ) {
        Objects.requireNonNull(eventId, "eventId");
        Objects.requireNonNull(actorId, "actorId");
        Objects.requireNonNull(recipientId, "recipientId");
        Objects.requireNonNull(createdAt, "createdAt");
        if (actorId.equals(recipientId)) {
            return Optional.empty();
        }
        return Optional.of(new Notification(eventId, actorId, recipientId, type, target, createdAt));
    }

    public Optional<Target> getTarget() {
        return Optional.ofNullable(target);
    }

    public String getTitle() {
        return type.title;
    }

    public String getContent() {
        return type.content;
    }

    public enum Type {
        COMMENT("새 댓글", "게시글에 새 댓글이 달렸습니다."),
        REPLY("새 답글", "댓글에 새 답글이 달렸습니다."),
        FOLLOW("새 팔로워", "새 팔로워가 있습니다."),
        POST_LIKE("새 좋아요", "게시글에 새 좋아요가 달렸습니다."),
        COMMENT_LIKE("새 좋아요", "댓글에 새 좋아요가 달렸습니다.");

        private final String title;
        private final String content;

        Type(String title, String content) {
            this.title = title;
            this.content = content;
        }
    }

    @Getter
    public static final class Target {

        private final String type = "POST";
        private final UUID id;

        private Target(UUID postUuid) {
            this.id = Objects.requireNonNull(postUuid, "postUuid");
        }
    }
}
