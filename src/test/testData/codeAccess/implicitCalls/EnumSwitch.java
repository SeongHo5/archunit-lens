package com.example.app;

import com.example.lib.Color;

public class EnumSwitch {
    // javac compiles the switch into a read of the switch map of the synthetic class EnumSwitch$1, whose initializer
    // calls values() and ordinal() and reads RED, and a call of ordinal() on the selector. None of it is evaluated.
    int statement(Color color) {
        switch (color) {
            case RED:
                return 1;
            default:
                return 0;
        }
    }

    int expression(Color color) {
        return switch (color) {
            case RED -> 1;
            case GREEN -> 2;
        };
    }

    Object written(Color color) {
        Color red = Color.RED; // read
        int ordinal = color.ordinal(); // ordinal
        return Color.values(); // values
    }
}
