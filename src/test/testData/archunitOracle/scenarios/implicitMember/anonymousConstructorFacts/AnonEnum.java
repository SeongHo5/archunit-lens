package com.example.anon;

public enum AnonEnum {
    FIRST {
        @Override
        int value() {
            return 1;
        }
    };

    int value() {
        return 0;
    }
}
