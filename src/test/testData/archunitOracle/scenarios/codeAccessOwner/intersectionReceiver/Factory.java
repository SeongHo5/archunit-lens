package com.example.access;

import java.util.function.Consumer;
import java.util.function.Supplier;

public class Factory {
    public static <T extends Base & Port> T make() {
        return null;
    }

    public static <T extends PortBase & Other> T makePortBase() {
        return null;
    }

    public static <T extends Port & SubApi> T makeInterfaces() {
        return null;
    }

    public static <T> T id(T value) {
        return value;
    }

    public static <T> T[] arr(T value) {
        return null;
    }

    public static <T> void each(T value, Consumer<T> action) {
    }

    public static <T> void later(T value, Supplier<Consumer<T>> action) {
    }
}
