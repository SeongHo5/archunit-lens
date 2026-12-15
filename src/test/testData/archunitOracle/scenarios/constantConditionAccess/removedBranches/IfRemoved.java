package com.example.access;

import com.example.infrastructure.InfraLog;

// javac removes the branch of a constant false condition with every access in it.
public class IfRemoved {
    static final boolean DEBUG = false;

    void run() {
        if (DEBUG) {
            InfraLog.enabled();
            InfraLog.level = 1;
            new InfraLog();
        }
    }
}
