package com.example.domain;

import com.example.infrastructure.InfraLog;

// A constant false condition keeps the else branch and its call.
public class ConstantConditionElseBranchTaken {
    static final boolean ENABLED = false;

    void run() {
        if (ENABLED) {
            return;
        } else {
            InfraLog.write();
        }
    }
}
