package com.example.domain;

import com.example.infrastructure.InfraLog;

// With a constant true right operand the parenthesized chain is open, so the right operand is generated.
public class NestedConstantOperandTaken {
    static final boolean DEBUG = true;

    static boolean tf() {
        return true;
    }

    boolean enabled() {
        return (tf() && DEBUG) && InfraLog.enabled();
    }
}
