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
    }
}
