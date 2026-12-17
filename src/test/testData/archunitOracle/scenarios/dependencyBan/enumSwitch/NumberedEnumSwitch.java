package com.example.domain;

import com.example.shared.Kinds;

// The switch map class belongs to the top-level class and is numbered after its anonymous classes
// (NumberedEnumSwitch$2), while the ordinal() call stays in the nested class that holds the switch.
public class NumberedEnumSwitch {
    Runnable first = new Runnable() {
        @Override
        public void run() {
        }
    };

    static class Inner {
        int rank() {
            return switch (Kinds.kind()) {
                case FIRST -> 1;
                default -> 0;
            };
        }
    }
}
