package com.example.position;

public class Shapes {
    static class StaticNested {
    }

    class Inner {
    }

    interface Api {
        class InInterface {
        }
    }

    enum Mode {
        A
    }

    record Point(int x) {
    }

    Runnable task() {
        return new Runnable() {
            @Override
            public void run() {
            }
        };
    }

    static Runnable staticTask() {
        return new Runnable() {
            @Override
            public void run() {
            }
        };
    }

    void locals() {
        class LocalClass {
        }
        record LocalRecord(int x) {
        }
        enum LocalEnum {
            A
        }
        interface LocalInterface {
        }
    }
}
