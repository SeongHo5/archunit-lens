package com.example.sel;

import java.util.List;

public class Members {
    @Marker public static final String NAME = "n";
    protected int count;
    private Object other;
    List<String> names;
    Unknown broken;

    public Members() {
    }

    Members(int count, String[] labels) {
    }

    @Marker
    public static String getName() {
        return NAME;
    }

    protected final int count(int base, long... rest) {
        return base;
    }

    void reset() {
    }

    @Traced
    private <T extends Number> T first(T value, List<T> values) {
        return value;
    }

    @Missing
    void unresolved() {
    }

    Unknown unknownReturn(Unknown value) {
        return value;
    }

    class Inner {
        Inner(int size) {
        }
    }

    static class Nested {
        Nested(int size) {
        }
    }
}
