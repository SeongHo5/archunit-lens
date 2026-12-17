package com.example.api;

import com.example.annotations.Legacy;

public interface Gateway {
    @Legacy
    default void call() {
    }

    void plain();
}
