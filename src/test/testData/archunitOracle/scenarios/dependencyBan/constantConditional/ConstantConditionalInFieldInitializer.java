package com.example.domain;

import com.example.infrastructure.InfraLog;

// The static initializer that javac generates from a field initializer loses the operand that is not selected too.
public class ConstantConditionalInFieldInitializer {
    static final boolean DEBUG = false;
    static final String NAME = DEBUG ? InfraLog.name() : null;
}
