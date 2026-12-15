package com.example.domain;

import com.example.infrastructure.InfraLog;

// With tf() || false the else branch is generated with its call.
public class NegatedConstantRightOperandElseTaken {
    static final boolean DEBUG = true;

    static boolean tf() {
        return true;
    }

    void run() {
        if (tf() || !DEBUG) {
            return;
        } else {
            InfraLog.write();
        }
    }
}
