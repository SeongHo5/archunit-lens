package com.example.domain;

import com.example.infrastructure.InfraLog;

// With a constant true right operand the body of the while loop is generated with its call.
public class ConstantRightOperandWhileTaken {
    static final boolean DEBUG = true;

    static boolean tf() {
        return true;
    }

    void run() {
        while (tf() && DEBUG) {
            InfraLog.write();
        }
    }
}
