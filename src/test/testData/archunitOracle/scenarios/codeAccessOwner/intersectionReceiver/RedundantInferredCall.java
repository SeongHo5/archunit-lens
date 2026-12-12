package com.example.access;

// javac infers T as the written Api & SubApi, so the erasure is Api, which declares call().
public class RedundantInferredCall {
    void use(Object value) {
        Factory.id((Api & SubApi) value).call();
    }
}
