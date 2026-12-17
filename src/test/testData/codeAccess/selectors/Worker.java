package com.example.web;

import com.example.acc.Base;

public class Worker {
    int call() {
        return Base.sm(); // top-level-worker
    }

    void local() {
        class LocalWorker {
            void go() {
                Base.sm(); // local-worker
            }
        }
        new LocalWorker().go();
    }
}
