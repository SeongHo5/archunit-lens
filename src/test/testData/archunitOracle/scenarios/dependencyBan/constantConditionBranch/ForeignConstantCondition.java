package com.example.domain;

import com.example.infrastructure.InfraLog;
import com.example.settings.Flags;

// A constant of another class is a constant expression too.
public class ForeignConstantCondition {
    void run() {
        if (Flags.DEBUG) {
            InfraLog.write();
        }
    }
}
