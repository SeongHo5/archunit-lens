package com.example.access;

import com.example.infrastructure.InfraLog;

// javac keeps only the constant true left operand of ||.
public class OrRemoved {
    static final boolean QUIET = true;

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
