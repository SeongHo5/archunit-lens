package com.example.access;

import com.example.infrastructure.InfraLog;

// An anonymous class in the branch of a constant true condition.
public class AnonymousClassInTakenBranch {
    static final boolean DEBUG = true;

    void run() {
        if (DEBUG) {
            Runnable task = new Runnable() {
                @Override
                public void run() {
                    InfraLog.enabled();
                }
            };
            task.run();
        }
    }
}
