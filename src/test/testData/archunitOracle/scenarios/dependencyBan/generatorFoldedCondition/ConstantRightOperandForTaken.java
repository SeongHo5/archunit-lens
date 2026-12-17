package com.example.domain;

import com.example.infrastructure.InfraLog;

// With a constant true right operand the body and the update of the for loop are generated with their calls.
public class ConstantRightOperandForTaken {
    static final boolean DEBUG = true;

    static boolean tf() {
        return true;
    }

    void run() {
        for (int i = 0; tf() && DEBUG; InfraLog.enabled()) {
            InfraLog.write();
        }
    }
}
