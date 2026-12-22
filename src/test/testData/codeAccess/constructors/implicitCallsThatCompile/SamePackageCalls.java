package org.example;
class SamePackageCalls {
    static class ValidAbstractSuper extends org.example.AbstractImplicit { ValidAbstractSuper() { super(); } }
    void run() {
        new org.example.PackageTarget();
    }
}
