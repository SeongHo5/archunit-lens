package com.example.domain;

import com.example.infrastructure.InfraLog;

// The detail message is skipped, but the anonymous class in it is written with its call.
public class AnonymousClassInSkippedAssert {
    static final boolean CHECKED = true;

    static boolean tf() {
        return false;
    }

    void run() {
        assert tf() || CHECKED : new Object() {
            @Override
            public String toString() {
                InfraLog.write();
                return "";
            }
        };
    }
}
