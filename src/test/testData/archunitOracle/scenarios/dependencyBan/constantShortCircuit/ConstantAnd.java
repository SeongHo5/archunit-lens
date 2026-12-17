package com.example.domain;

import com.example.infrastructure.InfraLog;

// javac keeps only the left operand of && when it is a constant false, so the call on the right leaves no trace.
public class ConstantAnd {
    static final boolean DEBUG = false;

    boolean enabled() {
        return DEBUG && InfraLog.enabled();
    }
}
