package com.example.app;

import com.example.lib.Base;
import com.example.lib.Task;

public class Anonymous {
    class Inner {
        Inner(int value) {
        }
    }

    Object thread() {
        return new Thread() { // thread
        };
    }

    Object namedThread() {
        return new Thread("worker") { // named-thread
        };
    }

    Object base() {
        return new Base() { // implicit-default-constructor
        };
    }

    // An abstract class with a protected constructor in another package.
    Object task() {
        return new Task(1) { // protected-abstract
        };
    }

    Runnable runnable() {
        return new Runnable() { // interface
            @Override
            public void run() {
            }
        };
    }

    Object inner(Anonymous outer) {
        return outer.new Inner(1) { // qualified-inner
        };
    }

    Object innerHere() {
        return new Inner(2) { // unqualified-inner
        };
    }

    // The constructor of a local class that captures a variable calls Thread() as well.
    Object local(String name) {
        class Worker extends Thread { // local-class
            @Override
            public void run() {
                name.length();
            }
        }
        return new Worker();
    }

    // javac rejects these: no enclosing instance of Anonymous in a static method, and no Base(int) constructor.
    static Object invalid() {
        Object first = new Inner(3) {
        };
        return new Base(1) {
        };
    }
}
