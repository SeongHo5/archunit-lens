package com.example.api;

public interface GenericApi<T> {
    void accept(T value);
}
