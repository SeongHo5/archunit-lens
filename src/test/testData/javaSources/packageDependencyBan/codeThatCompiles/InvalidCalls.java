package com.example.callers;
class InvalidCalls {
    static class BadSuper extends org.example.Base { BadSuper() { super(1); } }
    void run() {
        new org.example.Target();
        new org.example.HiddenTarget("x");
        new org.example.AbstractTarget();
        org.example.Target.call(1);
        org.example.Target.hidden();
        org.example.Target.instanceMethod();
        org.example.Target.secret = 1;
        int instance = org.example.Target.instanceField;
    }
}
