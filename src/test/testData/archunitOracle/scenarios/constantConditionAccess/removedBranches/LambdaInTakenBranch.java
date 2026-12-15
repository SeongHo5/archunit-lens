package com.example.access;

import com.example.infrastructure.InfraLog;

// A lambda in the branch of a constant true condition.
public class LambdaInTakenBranch {
    static final boolean DEBUG = true;

    void run() {
        if (DEBUG) {
            Runnable task = () -> InfraLog.enabled();
            task.run();
        }
    }
}
