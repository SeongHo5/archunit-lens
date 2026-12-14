package com.example.access;

import java.util.function.Consumer;

// The written target type makes the parameter SubApi, and the file has no intersection cast, so javac records SubApi.
public class YieldDeclaredCall {
    void use(int k) {
        Consumer<SubApi> action = switch (k) {
            default -> {
                yield p -> p.call();
            }
        };
    }
}
