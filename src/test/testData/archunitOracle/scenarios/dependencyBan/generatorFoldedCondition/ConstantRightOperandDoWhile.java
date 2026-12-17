package com.example.domain;

import com.example.infrastructure.InfraLog;

// A do loop generates its body before the condition, so its call stays although the condition is always false.
public class ConstantRightOperandDoWhile {
    static final boolean DEBUG = false;

    static boolean tf() {
        return true;
    }

    void run() {
        do {
            InfraLog.write();
        } while (tf() && DEBUG);
    }
}
