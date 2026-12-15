package com.example.domain;

import com.example.infrastructure.InfraLog;

// true && false is a constant false, so the third operand of the chain leaves no trace.
public class ConstantAndChain {
    static final boolean VERBOSE = true;
    static final boolean DEBUG = false;

    boolean enabled() {
        return VERBOSE && DEBUG && InfraLog.enabled();
    }
}
