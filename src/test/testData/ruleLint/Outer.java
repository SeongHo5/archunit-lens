package com.example.lint;

public class Outer {
    public static class Nested {
    }

    public @interface NestedMarker {
    }

    public static class NestedFailure extends Exception {
    }
}
