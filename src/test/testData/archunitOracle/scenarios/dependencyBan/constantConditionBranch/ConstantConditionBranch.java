package com.example.domain;

import com.example.infrastructure.InfraLog;

// javac removes the branch of a constant false condition, so the class file holds no call to InfraLog.
public class ConstantConditionBranch {
    static final boolean DEBUG = false;

    void run() {
        if (DEBUG) {
            InfraLog.write();
        }
    }
}
