package com.example.access;

public class Outer {
    public class Inner {
    }

    // The implicit super() of an inner superclass passes the enclosing instance: Inner.<init>(Outer).
    public class InnerChild extends Inner {
    }

    public class InnerChildWithConstructor extends Inner {
        public InnerChildWithConstructor(int value) {
        }
    }
}
