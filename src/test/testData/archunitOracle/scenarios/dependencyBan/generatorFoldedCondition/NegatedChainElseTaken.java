package com.example.domain;

import com.example.infrastructure.InfraLog;

// With a constant true right operand the chain is not constant, so the else branch is generated with its call.
public class NegatedChainElseTaken {
    static final boolean DEBUG = true;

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
