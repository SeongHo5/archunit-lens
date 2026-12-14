package com.example.access;

// javac keeps the written order of a cast: the erasure Port does not have call(), so javac casts to Api.
public class CastCall {
    void use(Object value) {
        ((Port & SubApi) value).call();
    }
}
