package com.example;
class Calls {
    static class InvalidSuper extends org.example.Base { InvalidSuper() { super(1); } }
    static class ValidSuper extends org.example.Base { ValidSuper() { super("x"); } }
    void constructors() {
        new org.example.Target();
        new org.example.Target(1.5);
        new org.example.Target("x");
        new org.example.HiddenTarget("x");
        new org.example.AbstractTarget();
    }
    static void methods(org.example.Target target) {
        org.example.Target.call(1);
        org.example.Target.hidden();
        org.example.Target.instanceMethod();
        org.example.Target.call("x");
        target.instanceMethod();
        org.example.Visible.shared();
    }
    static void fields(org.example.Target target) {
        org.example.Target.secret = 1;
        int instance = org.example.Target.instanceField;
        org.example.Target.open = 1;
        int read = target.instanceField;
        org.example.Visible.sharedField = 1;
    }
}
