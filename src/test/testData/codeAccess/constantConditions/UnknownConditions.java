package com.example;

import com.example.infrastructure.Infra;

class UnknownConditions {
    static boolean verbose;
    static final Boolean BOXED = false;

    void run(boolean flag) {
        if (verbose) {
            Infra.enabled();
        }
        if (BOXED) {
            Infra.level = 3;
        }
        boolean checked = flag && Infra.enabled();
        boolean quiet = false;
        if (quiet) {
            Infra.level = 4;
        }
        final boolean loud = flag;
        if (loud) {
            new Infra();
        }
    }
}
