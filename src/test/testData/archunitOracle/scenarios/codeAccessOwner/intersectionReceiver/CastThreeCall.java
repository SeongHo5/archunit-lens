package com.example.access;

// Three conjuncts in written order: the erasure Port does not have call(), so javac casts to Api.
public class CastThreeCall {
    void use(Object value) {
        ((Port & Other & SubApi) value).call();
    }
}
