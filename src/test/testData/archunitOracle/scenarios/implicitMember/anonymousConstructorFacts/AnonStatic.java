package com.example.anon;

public class AnonStatic {
    private AnonStatic() {
    }

    static Runnable make() {
        return new Runnable() {
            public void run() {
            }
        };
    }
}
