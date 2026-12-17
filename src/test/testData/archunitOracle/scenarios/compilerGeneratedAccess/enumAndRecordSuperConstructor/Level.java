package com.example.model;

// The first constructor delegates with this(...); the second calls Enum.<init>(String, int).
public enum Level {
    LOW,
    HIGH(2);

    private final int weight;

    Level() {
        this(1);
    }

    Level(int weight) {
        this.weight = weight;
    }
}
