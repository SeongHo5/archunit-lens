package com.example.app;

// javac writes a class of its own for each of the two, SwitchesOnMode$1 and Asserts$1, whose superclass is
// java.lang.Object. The interfaces themselves have no superclass.
interface SwitchesOnMode {
    static int read(Mode mode) {
        switch (mode) {
            case PLAIN:
                return 1;
            default:
                return 0;
        }
    }
}

interface Asserts {
    static void check(boolean flag) {
        assert flag;
    }
}
