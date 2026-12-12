package com.example.access;

public class NestedCaller {
    static class Worker {
        void go() {
            Util.run();
        }
    }

    class Helper {
        void go() {
            new Util().work();
        }
    }

    void direct() {
        Util.Nested.staticMethod();
    }

    void idle() {
    }
}
