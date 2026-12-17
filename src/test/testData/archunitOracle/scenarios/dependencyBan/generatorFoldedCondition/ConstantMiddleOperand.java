package com.example.domain;

import com.example.infrastructure.InfraLog;

// javac's code generator does not generate the operand after tf() && false, so the call leaves no trace.
public class ConstantMiddleOperand {
    static final boolean DEBUG = false;

    static boolean tf() {
        return true;
    }

    boolean enabled() {
        return tf() && DEBUG && InfraLog.enabled();
    }
}
