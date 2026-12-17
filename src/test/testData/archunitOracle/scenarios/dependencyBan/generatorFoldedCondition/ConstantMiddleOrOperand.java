package com.example.domain;

import com.example.infrastructure.InfraLog;

// The code generator does not generate the operand after tf() || true.
public class ConstantMiddleOrOperand {
    static final boolean DEBUG = false;

    static boolean tf() {
        return true;
    }

    boolean enabled() {
        return tf() || !DEBUG || InfraLog.enabled();
    }
}
