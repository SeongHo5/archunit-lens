package com.example.app;

import com.example.model.Color;

// The case label reads Color.RED in the switch map class ColorSwitch$1, not in ColorSwitch.
public class ColorSwitch {
    int code(Color color) {
        switch (color) {
            case RED:
                return 1;
            default:
                return 0;
        }
    }
}
