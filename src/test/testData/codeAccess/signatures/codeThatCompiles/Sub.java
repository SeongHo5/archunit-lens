package com.example;
class Sub extends org.example.Guarded {
    Sub() { super("x"); }
    void run(Sub other) {
        other.guardedMethod();
        int value = other.guardedField;
    }
}
