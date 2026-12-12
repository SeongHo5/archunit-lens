package com.example.domain;

import com.example.infrastructure.Infra;

import java.util.function.IntFunction;

public class ArrayConstructorReference {
    IntFunction<Object[]> factory() {
        return Infra[]::new;
    }
}
