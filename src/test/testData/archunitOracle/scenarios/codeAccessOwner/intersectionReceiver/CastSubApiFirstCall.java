package com.example.access;

// Written first, SubApi is the erasure and inherits call(), so javac records SubApi.
public class CastSubApiFirstCall {
    void use(Object value) {
        ((SubApi & Port) value).call();
    }
}
