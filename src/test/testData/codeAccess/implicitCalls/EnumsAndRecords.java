package com.example.app;

public class EnumsAndRecords {
    enum Mode { // enum-generated-constructor
        FAST,
        SLOW
    }

    enum Level {
        LOW,
        HIGH(2);

        final int weight;

        Level() {
            this(1);
        }

        Level(int weight) { // enum-constructor
            this.weight = weight;
        }
    }

    // The constant body calls the constructor of Operation, which depends on the bytecode target (#325).
    enum Operation { // enum-with-constant-body
        PLUS {
            @Override
            int apply(int left, int right) {
                return left + right;
            }
        };

        abstract int apply(int left, int right);
    }

    record Point(int x, int y) { // record-generated-canonical-constructor
    }

    record Compact(int x) {
        Compact { // record-compact-constructor
        }
    }

    record Explicit(int x) {
        Explicit(int x) { // record-explicit-canonical-constructor
            this.x = x;
        }
    }

    record Delegating(int x) { // record-generated-canonical-next-to-delegating
        Delegating() {
            this(0);
        }
    }
}
