package com.example.access;

// The same receiver calls sub(), which only SubApi declares, so javac records SubApi.
public class InferredArrayVarSubCall {
    void use(Object value) {
        var both = (Api & SubApi) value;
        Factory.arr(both)[0].sub();
    }
}
