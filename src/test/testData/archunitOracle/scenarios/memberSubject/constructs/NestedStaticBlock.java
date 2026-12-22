package com.example.construct;

public class NestedStaticBlock {
    public static class Nested {
        static {
            System.out.println("loaded");
        }
    }
}
