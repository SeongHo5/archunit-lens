package com.example.access;

import com.example.infrastructure.InfraLog;

// The operand of ?: that a constant false condition selects keeps its access.
public class ConditionalTaken {
    static final boolean DEBUG = false;

    boolean enabled() {
        return DEBUG ? false : InfraLog.enabled();
    }

    int level() {
        return DEBUG ? 0 : InfraLog.level;
    }

    Object create() {
        return DEBUG ? null : new InfraLog();
    }
}
