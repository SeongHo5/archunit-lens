package com.example.access;

// The first conjunct Api declares call(), so javac records Api.
public class CastDeclaringFirstCall {
    void use(Object value) {
        ((Api & Port) value).call();
    }
}
