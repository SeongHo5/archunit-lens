package com.example.shared;

import com.example.infrastructure.Infra;

import java.util.List;

public class Holder {
    public static Infra get() {
        return new Infra();
    }

    public static List<Infra> list() {
        return List.of(new Infra());
    }

    public static Object object() {
        return new Infra();
    }

    public static void consume(Object value) {
    }
}
