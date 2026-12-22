package com.example.rules;

import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.library.DependencyRules;
import com.tngtech.archunit.library.GeneralCodingRules;

import static com.tngtech.archunit.library.GeneralCodingRules.NO_CLASSES_SHOULD_USE_FIELD_INJECTION;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "com.example") class PredefinedRules {
    @ArchTest
    static final ArchRule no_field_injection = GeneralCodingRules.NO_CLASSES_SHOULD_USE_FIELD_INJECTION;

    @ArchTest
    static final ArchRule no_field_injection_static_import = (NO_CLASSES_SHOULD_USE_FIELD_INJECTION);

    @ArchTest
    static final ArchRule no_jodatime = GeneralCodingRules.NO_CLASSES_SHOULD_USE_JODATIME;

    @ArchTest
    static final ArchRule no_old_date_and_time = GeneralCodingRules.OLD_DATE_AND_TIME_CLASSES_SHOULD_NOT_BE_USED;

    @ArchTest
    static final ArchRule no_upper_packages = DependencyRules.NO_CLASSES_SHOULD_DEPEND_UPPER_PACKAGES;

    // A class of the project with the simple name and the constant name of ArchUnit's: not a predefined rule.
    @ArchTest
    static final ArchRule same_names_in_project = com.example.shared.GeneralCodingRules.NO_CLASSES_SHOULD_USE_FIELD_INJECTION;
}
