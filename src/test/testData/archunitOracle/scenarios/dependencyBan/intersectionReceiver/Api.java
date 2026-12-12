package com.example.shared;

public interface Api {
    void call();

    default void callAll(String... names) {
    }
}
