package com.example.selfcontained;

public class Outer {
    static int helper() {
        return 1;
    }

    static class Nested {
        int value() {
            return helper();
        }
    }
}
