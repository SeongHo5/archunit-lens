package com.example.domain;

import com.example.infrastructure.InfraLog;

// The operand before the constant is generated with its call.
public class OperandBeforeConstant {
    static final boolean DEBUG = false;

    boolean run() {
        return InfraLog.enabled() && DEBUG;
    }
}
