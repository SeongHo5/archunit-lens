package com.example.domain;

import com.example.infrastructure.InfraLog;

// javac removes the class literal in the operand of ?: that a constant true condition does not select.
public class ConstantConditionalClassLiteral {
    static final boolean PLAIN = true;

    Class<?> type() {
        return PLAIN ? Object.class : InfraLog.class;
    }
}
