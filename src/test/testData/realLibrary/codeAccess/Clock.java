package com.example.app;

import java.util.concurrent.TimeUnit;

import static java.util.concurrent.TimeUnit.SECONDS;

class Clock {
    Object qualifiedRead() {
        return TimeUnit.SECONDS;
    }

    Object staticImportRead() {
        return SECONDS;
    }

    Object otherConstant() {
        return TimeUnit.MINUTES;
    }

    int inlinedConstant() {
        return Integer.MAX_VALUE;
    }
}
