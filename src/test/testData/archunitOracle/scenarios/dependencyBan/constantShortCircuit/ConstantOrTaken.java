package com.example.domain;

import com.example.infrastructure.InfraLog;

// A constant false left operand of || keeps the right operand and its call.
public class ConstantOrTaken {
    static final boolean QUIET = false;

    boolean quiet() {
        return QUIET || InfraLog.enabled();
    }
}
