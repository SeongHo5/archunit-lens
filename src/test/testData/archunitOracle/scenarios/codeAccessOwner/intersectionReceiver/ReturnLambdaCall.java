package com.example.access;

// The returned lambda takes T, the written Api & SubApi of the cast, so its parameter erases to Api, which declares call().
public class ReturnLambdaCall {
    void use(Object value) {
        Factory.later((Api & SubApi) value, () -> {
            return p -> p.call();
        });
    }
}
