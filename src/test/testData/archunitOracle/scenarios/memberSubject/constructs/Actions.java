package com.example.construct;

public class Actions {
    public static Runnable anonymous() {
        return new Runnable() {
            @Override
            public void run() {
            }
        };
    }

    public static Runnable lambda() {
        return () -> {
        };
    }

    public static void local() {
        class Step {
        }
        new Step();
    }
}
