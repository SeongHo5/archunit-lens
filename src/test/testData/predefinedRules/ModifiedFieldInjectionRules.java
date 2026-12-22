package com.example.rules;

import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.library.GeneralCodingRules;

// Every name but because(...) resolves once ArchUnit is attached, as in FieldInjectionRules.
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "com.example") class ModifiedFieldInjectionRules {
    @ArchTest
    static final ArchRule no_field_injection = GeneralCodingRules.NO_CLASSES_SHOULD_USE_FIELD_INJECTION.because("tests need a constructor");
}
