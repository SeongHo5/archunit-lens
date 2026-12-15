package com.example.access;

import com.example.infrastructure.InfraLog;

// javac removes the operand of ?: that a constant false condition does not select.
public class ConditionalRemoved {
    static final boolean DEBUG = false;

    boolean enabled() {
        return DEBUG ? InfraLog.enabled() : false;
    }

    int level() {
        return DEBUG ? InfraLog.level : 0;
    }

    Object create() {
        return DEBUG ? new InfraLog() : null;
    }
}
