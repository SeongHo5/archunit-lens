package com.example.app;

public interface CallsItself {
    static void start() {
        stop();
    }

    static void stop() {
    }
}
