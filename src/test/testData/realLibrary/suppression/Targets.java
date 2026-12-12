package com.example.suppression;

class Unsuppressed {
    @Deprecated String unsuppressedField;
}

@SuppressWarnings("ArchUnitLens")
class SuppressedClass {
    @Deprecated String fieldOfSuppressedClass;
}

@SuppressWarnings("unrelated")
class UnrelatedSuppression {}

class SuppressedField {
    @SuppressWarnings("ArchUnitLens") @Deprecated String suppressedField;
    @Deprecated String sibling;
}
