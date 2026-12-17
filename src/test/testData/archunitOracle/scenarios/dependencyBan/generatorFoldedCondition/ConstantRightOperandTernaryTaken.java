package com.example.domain;

import com.example.infrastructure.InfraLog;

// With a constant true right operand the true operand of the conditional is generated with its call.
public class ConstantRightOperandTernaryTaken {
    static final boolean DEBUG = true;

    static boolean tf() {
        return true;
    }

    Object run() {
        return tf() && DEBUG ? InfraLog.enabled() : null;
    }
}
