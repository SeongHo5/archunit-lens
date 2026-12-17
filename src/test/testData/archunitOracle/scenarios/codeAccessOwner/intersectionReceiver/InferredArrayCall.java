package com.example.access;

// javac infers T as the written Api & SubApi, so the element erasure is Api, which declares call().
public class InferredArrayCall {
    void use(Object value) {
        Factory.arr((Api & SubApi) value)[0].call();
    }
}
