package com.example.domain;

import com.example.infrastructure.InfraLog;

// ArchUnit attributes the call of a lambda body to the method that creates the lambda, whose code is skipped.
public class LambdaInSkippedBranch {
    static final boolean DEBUG = false;

    static boolean tf() {
        return true;
    }

    void run() {
        if (tf() && DEBUG) {
            Runnable task = () -> InfraLog.write();
            task.run();
        }
    }
}
