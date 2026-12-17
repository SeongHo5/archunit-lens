package com.example.domain;

import com.example.infrastructure.InfraLog;

// javac removes the else branch of a constant true condition.
public class ConstantConditionElseBranch {
    static final boolean ENABLED = true;

    void run() {
        if (ENABLED) {
            return;
        } else {
            InfraLog.write();
        }
    }
}
