package com.example;

import com.example.infrastructure.Infra;

class RemovedConjunct {
    static final boolean DEBUG = false;

    void run() {
        Infra.enabled();
        if (DEBUG) {
            Infra.level = 1;
        }
    }
}
