package com.example.shared;

import com.example.infrastructure.Infra;

public class GenericBase<T extends Infra> {
    public GenericBase(T value) {
    }
}
