package com.example.domain;

import com.example.infrastructure.InfraLog;

// An anonymous class in the branch of a constant false condition.
public class AnonymousClassInRemovedBranch {
    static final boolean DEBUG = false;

    void run() {
        if (DEBUG) {
            new Runnable() {
                @Override
                public void run() {
                    InfraLog.write();
                }
            }.run();
        }
    }
}
