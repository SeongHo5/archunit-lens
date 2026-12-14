package com.example.anon;

public class AnonInstance {
    private AnonInstance() {
    }

    Runnable make() {
        return new Runnable() {
            public void run() {
            }
        };
    }
}
