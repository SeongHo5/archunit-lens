package com.example.construct;

interface Operations {
    void run();

    default void stop() {
    }

    static void reset() {
    }

    private void check() {
    }
}
