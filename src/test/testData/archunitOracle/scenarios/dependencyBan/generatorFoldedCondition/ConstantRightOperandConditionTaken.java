package com.example.domain;

import com.example.infrastructure.InfraLog;

// With a constant true right operand the branch is generated with its call.
public class ConstantRightOperandConditionTaken {
    static final boolean DEBUG = true;

    static boolean tf() {
        return true;
    }

    void run() {
        if (tf() && DEBUG) {
            InfraLog.write();
        }
    }
}
