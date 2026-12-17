package com.example.anon;

public class AnonField {
    private AnonField() {
    }

    static final Runnable TASK = new Runnable() {
        public void run() {
        }
    };
}
