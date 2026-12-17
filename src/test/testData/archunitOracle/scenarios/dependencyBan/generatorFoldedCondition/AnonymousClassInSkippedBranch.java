package com.example.domain;

import com.example.infrastructure.InfraLog;

// The code generator skips only the code of the branch: the anonymous class is written with its call.
public class AnonymousClassInSkippedBranch {
    static final boolean DEBUG = false;

    static boolean tf() {
        return true;
    }

    void run() {
        if (tf() && DEBUG) {
            new Object() {
                void log() {
                    InfraLog.write();
                }
            };
        }
    }
}
