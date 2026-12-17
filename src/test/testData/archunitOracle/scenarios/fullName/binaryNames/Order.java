package com.example.fullname;

public class Order {
    record Line(int amount) {
    }

    interface Port {
        enum Kind {
            IN, OUT
        }
    }

    static class helper {
    }

    class Inner<T> {
        class Deeper {
        }
    }

    Runnable task() {
        return new Runnable() {
            @Override
            public void run() {
            }
        };
    }

    void local() {
        class Line {
            class Part {
            }
        }
    }
}
