package com.example.domain;

import com.example.infrastructure.Infra;

public class InstanceofPattern {
    boolean test(Object value) {
        return value instanceof Infra infra && infra != null;
    }
}
