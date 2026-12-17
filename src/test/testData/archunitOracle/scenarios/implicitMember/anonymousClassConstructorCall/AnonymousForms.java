package com.example.access;

public class AnonymousForms {
    // The anonymous class constructor passes the argument on: Thread.<init>(String).
    Object named() {
        return new Thread("worker") {
        };
    }

    // An anonymous class of an interface extends Object: Object.<init>().
    Runnable task() {
        return new Runnable() {
            @Override
            public void run() {
            }
        };
    }

    // The superclass is an inner class, so the enclosing instance comes first: Holder$Inner.<init>(Holder, int).
    Object inner(Holder holder) {
        return holder.new Inner(1) {
        };
    }

    // A captured variable adds a constructor parameter of the anonymous class only: Thread.<init>().
    Object capturing(String name) {
        return new Thread() {
            @Override
            public void run() {
                name.length();
            }
        };
    }

    // A local class that captures a variable still calls Thread.<init>() from its implicit constructor.
    Object local(String name) {
        class Worker extends Thread {
            @Override
            public void run() {
                name.length();
            }
        }
        return new Worker();
    }
}
