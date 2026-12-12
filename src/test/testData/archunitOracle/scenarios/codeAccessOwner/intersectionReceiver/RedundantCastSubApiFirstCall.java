package com.example.access;

// Written first, SubApi is the erasure, so javac records SubApi.
public class RedundantCastSubApiFirstCall {
    void use(Object value) {
        ((SubApi & Api) value).call();
    }
}
