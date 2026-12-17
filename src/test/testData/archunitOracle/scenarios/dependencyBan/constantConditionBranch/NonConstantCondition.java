package com.example.domain;

import com.example.infrastructure.InfraLog;

// A field that is not final is no constant, so javac keeps the branch and its call.
public class NonConstantCondition {
    static boolean debug = false;

    void run() {
        if (debug) {
            InfraLog.write();
        }
    }
}
