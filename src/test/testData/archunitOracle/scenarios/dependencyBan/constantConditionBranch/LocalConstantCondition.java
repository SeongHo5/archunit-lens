package com.example.domain;

import com.example.infrastructure.InfraLog;

// A final local variable with a constant initializer is a constant variable.
public class LocalConstantCondition {
    void run() {
        final boolean debug = false;
        if (debug) {
            InfraLog.write();
        }
    }
}
