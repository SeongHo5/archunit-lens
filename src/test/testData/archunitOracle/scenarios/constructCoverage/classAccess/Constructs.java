package com.example.app;

import com.example.infra.Infra;
import com.example.infra.InfraBase;

class Box<T extends InfraBase> {
    void use(T value) {
        value.helper();
    }
}

class Outer {
    static class Nested {
        void run() {
            Infra.run();
        }
    }

    class Inner {
        int read() {
            return Infra.value;
        }
    }

    Runnable local() {
        class Local implements Runnable {
            @Override
            public void run() {
                Infra.run();
            }
        }
        return new Local();
    }

    Runnable anonymous() {
        return new Runnable() {
            @Override
            public void run() {
                Infra.run();
            }
        };
    }
}

record Point(int x) {
    Point {
        Infra.run();
    }
}

enum Mode {
    FAST {
        @Override
        void go() {
            Infra.run();
        }
    };

    abstract void go();
}

interface Contract {
    default void call() {
        Infra.run();
    }
}

sealed interface Shape permits Circle {
}

final class Circle implements Shape {
    void draw() {
        Infra.run();
    }
}
