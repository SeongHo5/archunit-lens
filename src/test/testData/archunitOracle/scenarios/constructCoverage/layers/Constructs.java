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

// Compliant constructs: the same kinds of class with nothing but their own package and the JDK.
class PlainBox<T extends Comparable<T>> {
    int compare(T left, T right) {
        return left.compareTo(right);
    }
}

class PlainOuter {
    static class Nested {
        String text = "x";
    }

    class Inner {
        int length(Nested nested) {
            return nested.text.length();
        }
    }

    Runnable local() {
        class Local implements Runnable {
            @Override
            public void run() {
                System.out.println(local());
            }
        }
        return new Local();
    }

    Runnable anonymous() {
        return new Runnable() {
            @Override
            public void run() {
                System.out.println(anonymous());
            }
        };
    }
}

record PlainPoint(int x, String name) {
}

enum PlainMode {
    SLOW,
    FAST {
        @Override
        int cost() {
            return 1;
        }
    };

    int cost() {
        return values().length;
    }
}

sealed interface PlainShape permits PlainCircle {
    default String describe() {
        return "shape " + this;
    }
}

final class PlainCircle implements PlainShape {
}
