package com.example.domain;

import com.example.infrastructure.InfraLog;

// The branch of a constant false condition inside a lambda body is removed from the method javac generates for it.
public class RemovedBranchInLambda {
    static final boolean DEBUG = false;

    Runnable task() {
        return () -> {
            if (DEBUG) {
                InfraLog.write();
            }
        };
    }
}
