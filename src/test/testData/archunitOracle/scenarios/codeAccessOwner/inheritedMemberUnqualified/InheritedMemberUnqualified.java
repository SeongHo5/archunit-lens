package com.example.access;

public class InheritedMemberUnqualified extends Base {
    void use() {
        staticMethod();
        staticField = 1;
        instanceMethod();
    }
}
