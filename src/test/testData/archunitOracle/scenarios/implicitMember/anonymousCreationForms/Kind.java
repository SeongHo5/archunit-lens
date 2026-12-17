package com.example.forms;

public enum Kind {
    A(new Object() {
    });

    private final Object value;

    Kind(Object value) {
        this.value = value;
    }
}
