package com.example.generated;

public class CapturedValue {
    public static Runnable capture(String text) {
        return new Runnable() {
            @Override
            public void run() {
                System.out.println(text);
            }
        };
    }
}
