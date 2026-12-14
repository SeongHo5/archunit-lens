package com.example.shared;

import com.example.infrastructure.InfraBase;
import com.example.infrastructure.InfraPort;
import com.example.infrastructure.InfraSubApi;

import java.util.function.Consumer;
import java.util.function.Supplier;

public class Factory {
    public static <T extends InfraBase & SharedPort> T make() {
        return null;
    }

    public static <T extends InfraPort & OtherPort> T makePort() {
        return null;
    }

    public static <T extends SharedPort & InfraSubApi> T makeInterfaces() {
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
