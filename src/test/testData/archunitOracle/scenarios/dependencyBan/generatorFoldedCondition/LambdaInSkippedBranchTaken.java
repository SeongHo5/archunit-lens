package com.example.domain;

import com.example.infrastructure.InfraLog;

// With a constant true right operand the lambda is created in the method, so its call is a dependency of it.
public class LambdaInSkippedBranchTaken {
    static final boolean DEBUG = true;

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
