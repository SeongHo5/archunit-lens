package com.example.domain;

import com.example.shared.Factory;

// javac infers the bound SharedPort & InfraSubApi ordered by glb, InfraSubApi first, so it records InfraSubApi.
public class InferredInterfacesCall {
    void use() {
        Factory.makeInterfaces().call();
    }
}
