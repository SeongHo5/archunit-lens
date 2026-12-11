package com.example.members;

import java.util.List;

class Members {
    @Deprecated String oldField;
    @SuppressWarnings("unchecked") String suppressedField;
    String plainField;

    @SafeVarargs
    static void safeVarargs(List<String>... lists) {}

    @SuppressWarnings("unchecked")
    void suppressedMethod() {}

    void plainMethod() {}
}
