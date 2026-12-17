package com.example.domain;

import com.example.infrastructure.InfraLog;
import com.example.settings.Flags;

// javac folds a condition composed of constants: !false && 2 > 3 is false.
public class ComposedConstantCondition {
    void run() {
        if (!Flags.DEBUG && (Flags.LEVEL > 3)) {
            InfraLog.write();
        }
    }
}
