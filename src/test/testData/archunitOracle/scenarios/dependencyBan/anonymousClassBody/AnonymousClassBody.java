package com.example.domain;

public class AnonymousClassBody {
    Runnable task() {
        return new Runnable() {
            @Override
            public void run() {
                com.example.infrastructure.Infra.run();
            }
        };
    }
}
