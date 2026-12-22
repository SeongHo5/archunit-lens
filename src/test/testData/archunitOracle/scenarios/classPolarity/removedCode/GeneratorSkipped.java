package com.example.removedclass;

public class GeneratorSkipped {
    private static final boolean DEBUG = false;

    public GeneratorSkipped() {
    }

    public static void run(boolean open) {
        if (open && DEBUG) {
            Object probe = new Object() {
                int count;

                void use() {
                }
            };
        }
    }
}
