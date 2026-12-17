package com.example.domain;

import com.example.infrastructure.InfraLog;

// With tf() || false the last operand is generated with its call.
public class ConstantMiddleOrOperandTaken {
    static final boolean DEBUG = true;

    static boolean tf() {
        return true;
    }

    boolean enabled() {
        return tf() || !DEBUG || InfraLog.enabled();
    }
}
