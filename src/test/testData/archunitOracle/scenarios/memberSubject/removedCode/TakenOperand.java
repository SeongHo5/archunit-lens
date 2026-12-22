package com.example.removed;

public class TakenOperand {
    private static final boolean DEBUG = false;

    public TakenOperand() {
    }

    public static boolean or() {
        return DEBUG || new Object() {
            int count;

            boolean use() {
                return true;
            }
        }.use();
    }

    public static Object conditional() {
        return DEBUG ? null : new Object() {
            int count;

            void use() {
            }
        };
    }
}
