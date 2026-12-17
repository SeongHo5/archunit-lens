package com.example.domain;

import com.example.infrastructure.InfraLog;

// The code generator skips only the code of the branch: the local class is written with its call.
public class LocalClassInSkippedBranch {
    static final boolean DEBUG = false;

    static boolean tf() {
        return true;
    }

    void run() {
        if (tf() && DEBUG) {
            class Logger {
                void log() {
                    InfraLog.write();
                }
            }
        }
    }
}
