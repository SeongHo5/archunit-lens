package com.example.priority.factory;

// Static methods only and a package-private constructor: breaks factory_constructors_are_private only.
public class IdFactory {
    IdFactory() {
    }

    public static long next() {
        return 1L;
    }
}
