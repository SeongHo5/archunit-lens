package com.example.app;

// Creates a local class and calls it: both are dependencies on the local class.
class Factory {
    void make() {
        class LocalImpl {
            void work() {
            }
        }
        new LocalImpl().work();
    }
}

// Creates a local class whose name the rule excludes.
class Helpers {
    void make() {
        class Helper {
        }
        new Helper();
    }
}

// Creates an anonymous class, which is a task.
class Starter {
    void start() {
        new Runnable() {
            @Override
            public void run() {
            }
        }.run();
    }
}

// Creates its constant through the constructor of the constant body.
enum Mode {
    PLAIN {
    }
}
