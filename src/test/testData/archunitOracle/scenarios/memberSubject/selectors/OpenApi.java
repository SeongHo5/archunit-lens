package com.example.api;

public interface OpenApi {
    void open();

    default String describe() {
        return "";
    }
}
