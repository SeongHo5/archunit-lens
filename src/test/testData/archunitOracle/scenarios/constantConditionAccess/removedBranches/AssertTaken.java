package com.example.access;

import com.example.infrastructure.InfraLog;

// A constant false condition always throws, so the detail message stays.
public class AssertTaken {
    static final boolean CHECKED = false;

    void enabled() {
        assert false : InfraLog.enabled();
    }

    void leveled() {
        assert CHECKED : InfraLog.level;
    }

    void created() {
        assert !true : new InfraLog();
    }
}
