package com.example.access;

public interface Api {
    default void defaultMethod() {
        helper();
    }

    private void helper() {
    }

    static void staticMethod() {
    }

    void abstractMethod();
}
