package com.example.access;

public class StaticMemberViaSubclassQualifier {
    void use() {
        Sub.staticMethod();
        Sub.staticField = 1;
    }
}
