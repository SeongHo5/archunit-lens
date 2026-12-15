package com.example.domain;

import com.example.infrastructure.InfraLog;

// A constant true left operand of && keeps the right operand and its call.
public class ConstantAndTaken {
    static final boolean DEBUG = true;

    boolean enabled() {
        return DEBUG && InfraLog.enabled();
    }
}
