package com.example.domain;

import com.example.shared.Holder;

public class ConstructorCall {
    void create() {
        Holder.consume(new com.example.infrastructure.Infra());
    }
}
