package com.example.access;

// T is the written Api & SubApi of the variable, so the parameter of the returned lambda erases to Api, which declares call().
public class ReturnLambdaVarCall {
    void use(Object value) {
        var both = (Api & SubApi) value;
        Factory.later(both, () -> {
            return p -> p.call();
        });
    }
}
