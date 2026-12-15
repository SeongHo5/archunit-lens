package com.example.domain;

import com.example.infrastructure.InfraLog;

// javac reduces DEBUG && enabled() to false and folds its negation to true, so both calls leave no trace.
public class NegatedReducedCondition {
    static final boolean DEBUG = false;

    void run() {
        if (!(DEBUG && InfraLog.enabled())) {
            return;
        } else {
            InfraLog.write();
        }
    }
}
