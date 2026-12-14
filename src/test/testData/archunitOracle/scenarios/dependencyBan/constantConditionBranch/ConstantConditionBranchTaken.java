package com.example.domain;

import com.example.infrastructure.InfraLog;

// A constant true condition keeps the branch and its call.
public class ConstantConditionBranchTaken {
    static final boolean DEBUG = true;

    void run() {
        if (DEBUG) {
            InfraLog.write();
        }
    }
}
