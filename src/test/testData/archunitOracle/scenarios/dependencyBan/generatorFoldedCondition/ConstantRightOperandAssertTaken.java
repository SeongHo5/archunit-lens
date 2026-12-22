package com.example.domain;

import com.example.infrastructure.InfraLog;

// With a constant false right operand the assert can fail, so the detail message is generated.
public class ConstantRightOperandAssertTaken {
    static final boolean CHECKED = false;

    static boolean tf() {
        return false;
    }

    void run() {
        assert tf() || CHECKED : InfraLog.enabled();
    }
}
