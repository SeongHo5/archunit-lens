package com.example.anon;

public class Holder {
    Runnable task() {
        return new Runnable() {
            @Override
            public void run() {
            }
        };
    }

    enum Mode {
        FAST {
        },
        SLOW
    }
}
