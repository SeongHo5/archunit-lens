package com.example.domain;

import com.example.infrastructure.Infra;

import java.util.function.Supplier;

public class ConstructorReference {
    Supplier<Object> factory() {
        return Infra::new;
    }
}
