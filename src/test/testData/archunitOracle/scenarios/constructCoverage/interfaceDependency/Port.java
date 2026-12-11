package com.example.domain;

public interface Port {
    com.example.infrastructure.Infra find();

    default com.example.infrastructure.Infra make() {
        return null;
    }
}
