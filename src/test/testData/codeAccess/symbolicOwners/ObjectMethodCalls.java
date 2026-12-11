package com.example;

import com.example.owners.Overriding;
import com.example.owners.Plain;

class ObjectMethodCalls {
    void run(Plain plain, Overriding overriding, Runnable task, Plain[] plains) throws InterruptedException {
        wait();
        this.notify();
        plain.hashCode();
        overriding.hashCode();
        task.hashCode();
        super.hashCode();
        plains.hashCode();
    }

    class Inner {
        void run() {
            hashCode();
        }
    }

    interface Defaults {
        default int unqualified() {
            return hashCode();
        }

        default int qualified() {
            return this.hashCode();
        }
    }
}
