package com.example.removedclass;

public class RemovedCatch {
    public RemovedCatch() {
    }

    public static void noStatement() {
        try {
        } catch (RuntimeException e) {
            Object probe = new Object() {
            };
            class InCatch {
                class Step {
                }
            }
        }
    }

    public static void noCode() {
        try {
            ;
        } catch (RuntimeException e) {
            class InCatchOfNoCode {
            }
        }
    }

    public static void inFinally() {
        try {
        } finally {
            class InFinally {
            }
        }
    }
}
