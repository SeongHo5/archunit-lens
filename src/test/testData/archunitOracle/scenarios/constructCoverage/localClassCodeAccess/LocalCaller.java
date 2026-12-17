package com.example.access;

public class LocalCaller {
    void outer() {
        class Step {
            void go() {
                Util.run();
            }
        }
        new Step().go();
    }

    void idle() {
    }
}
