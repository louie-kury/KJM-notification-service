package com.louiekury.notification.adapter.in.kafka;

final class InvalidFollowEventException extends RuntimeException {

    InvalidFollowEventException(String reason) {
        super(reason);
    }
}
