package com.example.domain;

import com.example.infrastructure.InfraLog;

// The operand of ?: that a constant false condition selects keeps its call.
public class ConstantConditionalTaken {
    static final boolean DEBUG = false;

    String name() {
        return DEBUG ? "none" : InfraLog.name();
    }
}
