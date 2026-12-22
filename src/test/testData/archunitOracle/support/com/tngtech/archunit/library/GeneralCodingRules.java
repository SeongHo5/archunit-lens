package com.tngtech.archunit.library;

import com.tngtech.archunit.lang.ArchRule;

// Stands in for ArchUnit's GeneralCodingRules in the ArchUnit Lens fixture, which has no ArchUnit on its class path, so
// that a predefined rule resolves there by its qualified name; ArchUnit Lens never reads the initializer. The oracle
// loads its rule classes through a parent-first class loader, so the rules run with the real constants of ArchUnit.
public final class GeneralCodingRules {
    public static final ArchRule NO_CLASSES_SHOULD_USE_JODATIME = null;
    public static final ArchRule NO_CLASSES_SHOULD_USE_FIELD_INJECTION = null;
    public static final ArchRule OLD_DATE_AND_TIME_CLASSES_SHOULD_NOT_BE_USED = null;

    private GeneralCodingRules() {
    }
}
