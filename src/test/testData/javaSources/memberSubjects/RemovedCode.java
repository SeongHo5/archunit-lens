package com.example.member.implicit;

public class RemovedCode {
    public static final boolean DEBUG = false;

    public static void run() {
        if (DEBUG) {
            Runnable removed = new Runnable() {
                int count;

                @Override
                public void run() {
                }
            };
            class Removed {
                class RemovedStep {
                    void useRemoved() {
                    }
                }
            }
        } else {
            Thread kept = new Thread() {
                int keptCount;
            };
            class Kept {
                class KeptStep {
                    void useKept() {
                    }
                }
            }
        }
    }
}
