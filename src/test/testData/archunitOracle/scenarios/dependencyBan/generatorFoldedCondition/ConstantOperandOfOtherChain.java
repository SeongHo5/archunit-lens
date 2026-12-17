package com.example.domain;

import com.example.infrastructure.InfraLog;

// tf() && false is always false, which an || chain does not skip: the right operand is generated with its call.
public class ConstantOperandOfOtherChain {
    static final boolean DEBUG = false;

    static boolean tf() {
        return true;
    }

    boolean enabled() {
        return tf() && DEBUG || InfraLog.enabled();
    }
}
