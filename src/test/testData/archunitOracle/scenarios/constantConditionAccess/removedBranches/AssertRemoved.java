package com.example.access;

import com.example.infrastructure.InfraLog;

// javac drops an assert whose condition is constant true, with its detail message.
public class AssertRemoved {
    static final boolean CHECKED = true;

    void enabled() {
        assert true : InfraLog.enabled();
    }

    void leveled() {
        assert CHECKED : InfraLog.level;
    }

    void created() {
        assert !false : new InfraLog();
    }
}
