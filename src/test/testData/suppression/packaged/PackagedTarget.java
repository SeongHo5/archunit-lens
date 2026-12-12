package com.example.suppression.packaged;

// The annotation in package-info.java of this package does not suppress; the one on a class does.
class PackagedTarget {
    com.example.forbidden.Api field;
}

@SuppressWarnings("ArchUnitLens")
class PackagedSuppressed {
    com.example.forbidden.Api field;
}
