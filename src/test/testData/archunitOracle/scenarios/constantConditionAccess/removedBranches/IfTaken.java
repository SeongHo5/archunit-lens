package com.example.access;

import com.example.infrastructure.InfraLog;

// A constant true condition keeps the branch with every access in it.
public class IfTaken {
    static final boolean DEBUG = true;

    void run() {
        if (DEBUG) {
            InfraLog.enabled();
            InfraLog.level = 1;
            new InfraLog();
        }
    }
}
