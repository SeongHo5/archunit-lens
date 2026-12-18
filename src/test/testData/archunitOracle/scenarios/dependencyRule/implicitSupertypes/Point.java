package com.example.app;

// javac writes java.lang.Record as the superclass, and equals(Object), hashCode(), and toString().
record Point(int x) {
}
