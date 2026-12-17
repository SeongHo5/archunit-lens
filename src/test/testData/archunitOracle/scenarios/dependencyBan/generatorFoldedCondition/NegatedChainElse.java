package com.example.domain;

import com.example.infrastructure.InfraLog;

// The negation of a chain that is always false is always true, so the else branch is skipped with its call.
public class NegatedChainElse {
    static final boolean DEBUG = false;

    static boolean tf() {
        return true;
    }

    void run() {
        if (!(tf() && DEBUG)) {
            return;
        } else {
            InfraLog.write();
        }
    }
}
