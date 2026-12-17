package com.example.domain;

import com.example.infrastructure.InfraLog;

// With tf() && true the last operand is generated with its call.
public class ConstantMiddleOperandTaken {
    static final boolean DEBUG = true;

    static boolean tf() {
        return true;
    }

    boolean enabled() {
        return tf() && DEBUG && InfraLog.enabled();
    }
}
