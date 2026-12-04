package com.louiekury.notification.adapter.in.kafka;

final class InvalidCommentEventException extends RuntimeException {

    InvalidCommentEventException(String reason) {
        super(reason);
    }
}
