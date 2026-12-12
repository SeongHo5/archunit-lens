package com.example.outside.lib;

public class Util {
    static class Inner {
    }

    Runnable task() {
        return new Runnable() {
            @Override
            public void run() {
            }
        };
    }
}
