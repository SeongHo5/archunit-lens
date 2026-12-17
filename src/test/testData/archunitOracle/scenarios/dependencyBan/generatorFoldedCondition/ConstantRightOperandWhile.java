package com.example.domain;

import com.example.infrastructure.InfraLog;

// The code generator does not generate the body of a while loop whose condition is always false.
public class ConstantRightOperandWhile {
    static final boolean DEBUG = false;

    static boolean tf() {
        return true;
    }

    void run() {
        while (tf() && DEBUG) {
            InfraLog.write();
        }
    }
}
