package com.example.domain;

enum Status {
    OPEN,
    CLOSED {
        @Override
        Status next() {
            return OPEN;
        }
    };

    Status next() {
        return values()[ordinal() + 1];
    }
}
