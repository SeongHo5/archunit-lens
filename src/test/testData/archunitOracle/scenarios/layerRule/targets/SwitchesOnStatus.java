package com.example.app;

import com.example.internal.Status;

// javac reads the constants of the enum in a class of its own, SwitchesOnStatus$1.
public interface SwitchesOnStatus {
    static int read(Status status) {
        switch (status) {
            case OPEN:
                return 1;
            default:
                return 0;
        }
    }
}
