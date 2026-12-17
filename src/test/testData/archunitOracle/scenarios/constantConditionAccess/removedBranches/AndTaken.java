package com.example.access;

import com.example.infrastructure.InfraLog;

// A constant true left operand of && keeps the right operand.
public class AndTaken {
    static final boolean DEBUG = true;

    boolean enabled() {
        return DEBUG && InfraLog.enabled();
    }

    boolean leveled() {
        return DEBUG && InfraLog.level > 0;
    }

    boolean created() {
        return DEBUG && new InfraLog() != null;
    }
}
