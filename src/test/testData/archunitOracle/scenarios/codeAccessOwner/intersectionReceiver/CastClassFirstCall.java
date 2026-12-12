package com.example.access;

// The class Base comes first and does not have call(), so javac casts to Api.
public class CastClassFirstCall {
    void use(Object value) {
        ((Base & SubApi) value).call();
    }
}
