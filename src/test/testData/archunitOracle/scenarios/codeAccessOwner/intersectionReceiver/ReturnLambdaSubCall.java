package com.example.access;

// The same parameter calls sub(), which SubApi declares, so javac records SubApi.
public class ReturnLambdaSubCall {
    void use(Object value) {
        Factory.later((Api & SubApi) value, () -> {
            return p -> p.sub();
        });
    }
}
