package com.example.domain;

public class MethodReference {
    Runnable task() {
        return com.example.infrastructure.Infra::run;
    }
}
