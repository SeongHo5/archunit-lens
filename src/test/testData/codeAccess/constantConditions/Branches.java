package com.example;

import com.example.infrastructure.Infra;

class Branches {
    static final boolean DEBUG = false;

    void ifStatement() {
        if (DEBUG) {
            Infra.enabled();
            Infra.level = 1;
            new Infra();
        } else {
            Infra.level = 2;
        }
    }

    void foreignConstant() {
        if (Infra.OFF) {
            Infra.enabled();
        }
    }

    void localConstant() {
        final boolean trace = true;
        if (trace) {
            new Infra();
        } else {
            Infra.enabled();
        }
    }

    Object conditional() {
        return DEBUG ? new Infra() : Infra.enabled();
    }

    boolean shortCircuit() {
        boolean removed = DEBUG && Infra.enabled() || !DEBUG || Infra.level > 0;
        return Infra.level > 0 && DEBUG;
    }

    void assertion() {
        assert !DEBUG : Infra.enabled();
        assert DEBUG : new Infra();
    }
}
