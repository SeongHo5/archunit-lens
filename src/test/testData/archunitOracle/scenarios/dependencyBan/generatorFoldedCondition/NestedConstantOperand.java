package com.example.domain;

import com.example.infrastructure.InfraLog;

// A parenthesized chain that is always false, as the left operand, skips the right operand.
public class NestedConstantOperand {
    static final boolean DEBUG = false;

    static boolean tf() {
        return true;
    }

    boolean enabled() {
        return (tf() && DEBUG) && InfraLog.enabled();
    }
}
