package com.example.rules;

import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.library.*;

// GeneralCodingRules comes from an on-demand import, so a class of that name in com.example.rules takes precedence.
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "com.example") class OnDemandImportRules {
    @ArchTest
    static final ArchRule on_demand_field_injection = GeneralCodingRules.NO_CLASSES_SHOULD_USE_FIELD_INJECTION;
}
