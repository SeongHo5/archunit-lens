package com.example.domain;

import com.example.infrastructure.InfraLog;

// javac removes the instanceof check together with the branch.
public class TypeCheckInRemovedBranch {
    static final boolean DEBUG = false;

    boolean check(Object value) {
        if (DEBUG) {
            return value instanceof InfraLog;
        }
        return false;
    }
}
