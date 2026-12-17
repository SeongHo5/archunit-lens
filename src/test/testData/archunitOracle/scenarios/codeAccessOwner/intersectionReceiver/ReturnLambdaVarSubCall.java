package com.example.access;

// The same parameter calls sub(), which SubApi declares, so javac records SubApi.
public class ReturnLambdaVarSubCall {
    void use(Object value) {
        var both = (Api & SubApi) value;
        Factory.later(both, () -> {
            return p -> p.sub();
        });
    }
}
