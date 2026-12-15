package com.example.domain;

import com.example.infrastructure.InfraLog;

// javac reduces the condition to its constant false left operand and then removes the branch as well.
public class ConstantAndCondition {
    static final boolean DEBUG = false;

    void run() {
        if (DEBUG && InfraLog.enabled()) {
            InfraLog.write();
        }
    }
}
