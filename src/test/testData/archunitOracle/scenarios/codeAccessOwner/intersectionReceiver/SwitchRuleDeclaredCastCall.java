package com.example.access;

import java.util.function.Consumer;

// The written target type makes the parameter SubApi, so javac records SubApi; the intersection cast next to it does not
// reach the lambda.
public class SwitchRuleDeclaredCastCall {
    void use(Object value, int k) {
        Api both = (Api & SubApi) value;
        Consumer<SubApi> action = switch (k) {
            default -> p -> p.call();
        };
    }
}
