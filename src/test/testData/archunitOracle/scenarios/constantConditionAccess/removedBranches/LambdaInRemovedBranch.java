package com.example.access;

import com.example.infrastructure.InfraLog;

// A lambda in the branch of a constant false condition.
public class LambdaInRemovedBranch {
    static final boolean DEBUG = false;

    void run() {
        if (DEBUG) {
            Runnable task = () -> InfraLog.enabled();
            task.run();
        }
    }
}
