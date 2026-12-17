package com.example.anon;

public class AnonCapture {
    private AnonCapture() {
    }

    Runnable make(String text) {
        return new Runnable() {
            public void run() {
                System.out.println(text);
            }
        };
    }
}
