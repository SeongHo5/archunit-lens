package com.example.mem;

record Explicit(int x) {
    Explicit {
    }

    public final int x() {
        return x;
    }

    @Override
    public String toString() {
        return "";
    }
}
