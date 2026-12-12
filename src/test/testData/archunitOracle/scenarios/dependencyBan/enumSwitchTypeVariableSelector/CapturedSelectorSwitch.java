package com.example.domain;

import com.example.shared.Box;

// The selector has the type of a captured type variable, not of the enum, so javac compiles a pattern switch that
// passes the selector to an invokedynamic instead of reading ordinal().
public class CapturedSelectorSwitch {
    int rank(Box<?> box) {
        return switch (box.get()) {
            default -> 0;
        };
    }
}
