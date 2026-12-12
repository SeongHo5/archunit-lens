package com.example.local;

public class LocalCapture {
    private LocalCapture() {
    }

    void make(String text) {
        class Step {
            void show() {
                System.out.println(text);
            }
        }
    }
}
