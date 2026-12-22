package com.example;
class InvalidImplicitCalls extends org.example.ImplicitTarget {
    InvalidImplicitCalls() { super("argument"); }
    void run() {
        new org.example.ImplicitTarget("argument");
        new org.example.AbstractImplicit();
        new org.example.ExplicitTarget();
        new org.example.PackageTarget();
        new missing.ImplicitTarget();
    }
}
