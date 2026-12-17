package com.example.domain;

public enum Registry {
    INSTANCE,
    SPECIAL {
        void use(com.example.infrastructure.Infra infra) {
        }
    };

    com.example.infrastructure.Infra infra;
}
