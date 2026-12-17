package com.example.access;

// The same parameter calls sub(), which SubApi declares, so javac records SubApi.
public class LambdaArgumentSubCall {
    void use(Object value) {
        Factory.each((Api & SubApi) value, p -> p.sub());
    }
}
