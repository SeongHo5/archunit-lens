package com.example.removedclass;

public class TakenIfBranch {
    private static final boolean DEBUG = false;

    public TakenIfBranch() {
    }

    public static void run() {
        if (!DEBUG) {
            Object probe = new Object() {
                int count;

                void use() {
                }
            };
            class Local {
                int count;

                void use() {
                }

                class Step {
                    int count;

                    void use() {
                    }
                }
            }
        }
    }
}
