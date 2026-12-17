package com.example.access;

public class UnboundedReceiver<T> {
    int run(T value) {
        return value.hashCode();
    }
}
