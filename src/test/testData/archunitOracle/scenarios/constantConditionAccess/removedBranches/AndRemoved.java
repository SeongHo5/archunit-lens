package com.example.access;

import com.example.infrastructure.InfraLog;

// javac keeps only the constant false left operand of &&.
public class AndRemoved {
    static final boolean DEBUG = false;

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
