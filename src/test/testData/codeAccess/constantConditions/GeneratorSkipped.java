package com.example;

import com.example.infrastructure.Infra;

class GeneratorSkipped {
    static final boolean DEBUG = false;
    static final boolean ON = true;

    void branches(boolean flag) {
        if (flag && DEBUG) {
            Infra.level = 1;
        } else {
            Infra.level = 2;
        }
        if (flag || !DEBUG) {
            Infra.level = 3;
        } else {
            Infra.level = 4;
        }
        if (!(flag && DEBUG)) {
            Infra.level = 5;
        } else {
            Infra.level = 6;
        }
        int picked = flag && DEBUG
            ? (Infra.level = 7)
            : (Infra.level = 8);
        if (flag && ON) {
            Infra.level = 9;
        } else {
            Infra.level = 10;
        }
    }

    boolean operands(boolean flag) {
        boolean skippedAnd = flag && DEBUG && (Infra.level = 11) > 0;
        boolean skippedOr = flag || !DEBUG || (Infra.level = 12) > 0;
        boolean skippedAfterNestedFalse = (flag && DEBUG) && (Infra.level = 13) > 0;
        boolean skippedAfterNestedTrue = (flag || ON) || (Infra.level = 14) > 0;
        boolean beforeConstant = (Infra.level = 15) > 0 && DEBUG;
        boolean otherOperator = flag && DEBUG || (Infra.level = 16) > 0;
        boolean notShortCircuit = flag & DEBUG & (Infra.level = 17) > 0;
        return skippedAnd || skippedOr || skippedAfterNestedFalse || skippedAfterNestedTrue || beforeConstant
            || otherOperator || notShortCircuit;
    }

    void loops(boolean flag) {
        while (flag && DEBUG) {
            Infra.level = 18;
        }
        for (int i = 0; flag && DEBUG; Infra.level = 19) {
            Infra.level = 20;
        }
        for (Infra.level = 21; flag && DEBUG; ) {
        }
        do {
            Infra.level = 22;
        } while (flag && DEBUG);
        while (flag && ON) {
            Infra.level = 23;
        }
    }

    void assertions(boolean flag) {
        assert flag || ON : Infra.level = 28;
        assert flag && ON : Infra.level = 29;
        assert (Infra.level = 30) > 0 || ON;
    }

    void classes(boolean flag) {
        if (flag && DEBUG) {
            Runnable lambda = () -> Infra.level = 24;
            class Local {
                void go() {
                    Infra.level = 25;
                }
            }
            new Object() {
                void go() {
                    Infra.level = 26;
                    if (flag && DEBUG) {
                        Infra.level = 27;
                    }
                }
            };
        }
    }
}
