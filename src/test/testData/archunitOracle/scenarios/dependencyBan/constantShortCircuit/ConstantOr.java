package com.example.domain;

import com.example.infrastructure.InfraLog;

// javac keeps only the left operand of || when it is a constant true, so the call on the right leaves no trace.
public class ConstantOr {
    static final boolean QUIET = true;

    boolean quiet() {
        return QUIET || InfraLog.enabled();
    }
}
