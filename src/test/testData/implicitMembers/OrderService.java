package com.example.service;

@Marker
public class OrderService<T> {
    void schedule() {
        new Runnable() {
            @Override
            public void run() {
            }
        };
    }

    @Marker
    enum ModeService {
        FAST {
        },
        SLOW
    }
}
