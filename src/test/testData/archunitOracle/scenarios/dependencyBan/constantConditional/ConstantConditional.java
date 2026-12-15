package com.example.domain;

import com.example.infrastructure.InfraLog;

// javac removes the operand of ?: that a constant false condition does not select, with the call in it.
public class ConstantConditional {
    static final boolean DEBUG = false;

    String name() {
        return DEBUG ? InfraLog.name() : "none";
    }
}
