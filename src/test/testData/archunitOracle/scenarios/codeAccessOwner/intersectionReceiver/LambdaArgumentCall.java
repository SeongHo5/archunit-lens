package com.example.access;

// T is the written Api & SubApi of the cast, so the lambda parameter erases to Api, which declares call().
public class LambdaArgumentCall {
    void use(Object value) {
        Factory.each((Api & SubApi) value, p -> p.call());
    }
}
