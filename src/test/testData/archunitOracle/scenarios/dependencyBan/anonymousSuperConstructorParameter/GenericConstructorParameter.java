package com.example.domain;

import com.example.shared.GenericConstructorBase;
import com.example.shared.SharedInfra;

// The type variable of a generic constructor is erased to its bound, Infra.
public class GenericConstructorParameter {
    Object create(SharedInfra value) {
        return new GenericConstructorBase(value) {
        };
    }
}
