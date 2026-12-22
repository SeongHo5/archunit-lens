package org.example;
class SamePackageCalls {
    void run() {
        new org.example.HiddenTarget("x");
    }
}
