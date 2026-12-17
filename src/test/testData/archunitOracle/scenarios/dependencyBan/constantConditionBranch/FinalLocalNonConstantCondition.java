package com.example.domain;

import com.example.infrastructure.InfraLog;

// A final local variable whose initializer is no constant expression is no constant variable, so javac keeps the call.
public class FinalLocalNonConstantCondition {
    void run(boolean flag) {
        final boolean debug = flag;
        if (debug) {
            InfraLog.write();
        }
    }
}
