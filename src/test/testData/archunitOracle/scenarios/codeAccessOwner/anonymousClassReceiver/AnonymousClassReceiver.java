package com.example.access;

public class AnonymousClassReceiver {
    void start() {
        new Thread() {
            @Override
            public void run() {
            }
        }.start();
    }
}
