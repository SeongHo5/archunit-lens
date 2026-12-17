package com.example.domain;

import com.example.infrastructure.InfraLog;

// A local variable that is only effectively final is no constant variable, so javac keeps the branch and its call.
public class EffectivelyFinalLocalCondition {
    void run() {
        boolean debug = false;
        if (debug) {
            InfraLog.write();
        }
    }
}
