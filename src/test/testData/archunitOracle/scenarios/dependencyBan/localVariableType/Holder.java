package com.example.shared;

import com.example.infrastructure.Infra;

public class Holder {
    public static Infra get() {
        return new Infra();
    }

    public static void consume(Object value) {
    }
}
