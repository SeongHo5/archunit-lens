package com.example.domain;

import com.example.infrastructure.InfraLog;

// The code generator folds tf() && false to a false jump and skips the true operand of the conditional with its call.
public class ConstantRightOperandTernary {
    static final boolean DEBUG = false;

    static boolean tf() {
        return true;
    }

    Object run() {
        return tf() && DEBUG ? InfraLog.enabled() : null;
    }
}
