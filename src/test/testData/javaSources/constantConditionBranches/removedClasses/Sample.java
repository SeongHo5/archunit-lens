package com.example;

class Sample {
    static final boolean DEBUG = false;
    class Member {}

    void run(boolean open) {
        if (DEBUG) {
            class Removed { class RemovedStep { void go() { class RemovedInStep {} } } }
        } else {
            class Kept { class KeptStep {} }
        }
        if (open && DEBUG) {
            class Skipped { class SkippedStep {} void go() { if (DEBUG) { class RemovedInSkipped {} } } }
        }
    }
}
