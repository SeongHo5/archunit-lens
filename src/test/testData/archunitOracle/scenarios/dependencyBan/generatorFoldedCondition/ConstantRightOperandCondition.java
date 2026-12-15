package com.example.domain;

import com.example.infrastructure.InfraLog;

// The condition is no constant expression, but javac's code generator folds tf() && false to a false jump and skips
// the branch with its call.
public class ConstantRightOperandCondition {
    static final boolean DEBUG = false;

    static boolean tf() {
        return true;
    }

    void run() {
        if (tf() && DEBUG) {
            InfraLog.write();
        }
    }
}
