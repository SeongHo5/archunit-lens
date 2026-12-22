package com.example;
import org.example.AbstractImplicit;
import org.example.ImplicitTarget;
class OtherPackageCalls {
    static class InvalidSuper extends ImplicitTarget { InvalidSuper() { super(1); } }
    static class ValidSuper extends ImplicitTarget { ValidSuper() { super(); } }
    void run() {
        new ImplicitTarget(1);
        new ImplicitTarget();
        new AbstractImplicit();
        new org.example.PackageTarget();
    }
}
