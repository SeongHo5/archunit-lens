package com.example.access;

// The variable keeps the written type Api & SubApi, which javac infers as T, so the element erasure is Api.
public class InferredArrayVarCall {
    void use(Object value) {
        var both = (Api & SubApi) value;
        Factory.arr(both)[0].call();
    }
}
