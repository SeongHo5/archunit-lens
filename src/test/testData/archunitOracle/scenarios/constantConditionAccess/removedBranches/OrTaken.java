package com.example.access;

import com.example.infrastructure.InfraLog;

// A constant false left operand of || keeps the right operand.
public class OrTaken {
    static final boolean QUIET = false;

    boolean enabled() {
        return QUIET || InfraLog.enabled();
    }

    boolean leveled() {
        return QUIET || InfraLog.level > 0;
    }

    boolean created() {
        return QUIET || new InfraLog() != null;
    }
}
