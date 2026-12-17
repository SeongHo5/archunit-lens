package com.example.domain;

import com.example.infrastructure.InfraLog;

// javac's code generator folds tf() || true to a true jump and skips the else branch with its call.
public class NegatedConstantRightOperandElse {
    static final boolean DEBUG = false;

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
