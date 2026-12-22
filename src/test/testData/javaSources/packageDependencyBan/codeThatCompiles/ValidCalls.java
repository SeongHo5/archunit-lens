package com.example.callers;
class ValidCalls {
    static class GoodSuper extends org.example.Base { GoodSuper() { super("x"); } }
    void run() {
        new org.example.Target("x");
        org.example.Target.call("x");
        org.example.Target.open = 1;
    }
}
