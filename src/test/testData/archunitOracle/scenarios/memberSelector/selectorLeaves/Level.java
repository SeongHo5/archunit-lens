package com.example.selector.type;

// javac adds the name and the ordinal to the constructor of an enum: its raw parameter types are (String, int, int).
public enum Level {
    LOW(1);

    Level(int value) {
    }
}
