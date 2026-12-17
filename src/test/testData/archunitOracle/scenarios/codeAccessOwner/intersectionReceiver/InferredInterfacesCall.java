package com.example.access;

// javac infers the bound Port & SubApi ordered by glb, SubApi first, so it records SubApi.
public class InferredInterfacesCall {
    void use() {
        Factory.makeInterfaces().call();
    }
}
