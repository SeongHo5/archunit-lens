package com.example.access;

// The same receiver calls sub(), which only SubApi declares, so javac records SubApi.
public class InferredArraySubCall {
    void use(Object value) {
        Factory.arr((Api & SubApi) value)[0].sub();
    }
}
