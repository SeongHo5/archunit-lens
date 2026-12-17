package com.example.domain;

import com.example.infrastructure.InfraLog;

// A constant right operand does not remove the left one.
public class ConstantRightOperand {
    static final boolean DEBUG = false;

    boolean enabled() {
        return InfraLog.enabled() && DEBUG;
    }
}
