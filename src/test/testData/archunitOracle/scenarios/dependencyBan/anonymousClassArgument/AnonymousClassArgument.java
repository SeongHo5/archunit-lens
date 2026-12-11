package com.example.domain;

public class AnonymousClassArgument {
    Object worker() {
        return new Thread(new com.example.infrastructure.Infra().toString()) {
        };
    }
}
