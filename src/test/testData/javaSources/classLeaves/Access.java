package com.example.access;

public class Access {
    private static final class Ok {
    }

    protected static class ProtectedStatic {
    }

    interface Port {
        class InPort {
        }
    }

    enum Kind {
        A
    }

    enum Plugged implements Runnable {
        A {
            @Override
            public void run() {
            }
        }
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

    void local() {
        class Local {
        }
    }
}
