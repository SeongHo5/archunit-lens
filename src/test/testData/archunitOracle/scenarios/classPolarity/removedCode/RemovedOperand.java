package com.example.removedclass;

public class RemovedOperand {
    private static final boolean DEBUG = false;

    public RemovedOperand() {
    }

    public static boolean and() {
        return DEBUG && new Object() {
            int count;

            boolean use() {
                return true;
            }
        }.use();
    }

    public static Object conditional() {
        return DEBUG ? new Object() {
            int count;

            void use() {
            }
        } : null;
    }
}
