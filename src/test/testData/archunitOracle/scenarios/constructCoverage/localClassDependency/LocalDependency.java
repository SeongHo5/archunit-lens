package com.example.domain;

public class LocalDependency {
    void outer() {
        class Step {
            com.example.infrastructure.Infra infra;
        }
        new Step();
    }
}
