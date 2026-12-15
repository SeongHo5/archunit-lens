package com.example.access;

import com.example.infrastructure.InfraLog;

// An anonymous class in the branch of a constant false condition.
public class AnonymousClassInRemovedBranch {
    static final boolean DEBUG = false;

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
