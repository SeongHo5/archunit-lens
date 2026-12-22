package com.example.access;

import com.example.infrastructure.InfraLog;

public class MemberOfLocalClassInRemovedBranch {
    private static final boolean DEBUG = false;

    void call() {
        if (DEBUG) {
            class Local {
                class Step {
                    void log() {
                        InfraLog.enabled();
                    }
                }
            }
        }
    }
}
