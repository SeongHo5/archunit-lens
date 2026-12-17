package com.example.shared;

import com.example.infrastructure.Infra;

public class GenericConstructorBase {
    public <U extends Infra> GenericConstructorBase(U value) {
    }
}
