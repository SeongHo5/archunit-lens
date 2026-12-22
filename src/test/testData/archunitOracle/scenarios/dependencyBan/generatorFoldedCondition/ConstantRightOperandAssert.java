package com.example.domain;

import com.example.infrastructure.InfraLog;

// The condition is always true, so the code that throws with the detail message is skipped.
public class ConstantRightOperandAssert {
    static final boolean CHECKED = true;

    static boolean tf() {
        return false;
    }

    void run() {
        assert tf() || CHECKED : InfraLog.enabled();
    }
}
