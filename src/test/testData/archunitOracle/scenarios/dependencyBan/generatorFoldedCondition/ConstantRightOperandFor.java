package com.example.domain;

import com.example.infrastructure.InfraLog;

// The code generator does not generate the body and the update of a for loop whose condition is always false.
public class ConstantRightOperandFor {
    static final boolean DEBUG = false;

    static boolean tf() {
        return true;
    }

    void run() {
        for (int i = 0; tf() && DEBUG; InfraLog.enabled()) {
            InfraLog.write();
        }
    }
}
