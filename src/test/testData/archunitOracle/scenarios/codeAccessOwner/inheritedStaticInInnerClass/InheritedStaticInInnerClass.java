package com.example.access;

public class InheritedStaticInInnerClass extends Base {
    class Inner {
        void use() {
            staticMethod();
            staticField = 2;
        }
    }
}
