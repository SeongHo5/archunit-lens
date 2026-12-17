package com.example.rules;

import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.library.GeneralCodingRules;

// Every name resolves once ArchUnit is attached, so the cached entry depends on Java changes only through them.
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "com.example") class FieldInjectionRules {
    @ArchTest
    static final ArchRule no_field_injection = GeneralCodingRules.NO_CLASSES_SHOULD_USE_FIELD_INJECTION;
}
