package com.example.rules;

import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.library.GeneralCodingRules;

import static com.tngtech.archunit.library.GeneralCodingRules.OLD_DATE_AND_TIME_CLASSES_SHOULD_NOT_BE_USED;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "com.example") class ModifiedPredefinedRules {
    private static final String REASON = "the " + "platform has a better API";

    @ArchTest
    static final ArchRule another_reason = GeneralCodingRules.NO_CLASSES_SHOULD_USE_JODATIME.because(REASON);

    @ArchTest
    static final ArchRule another_description = OLD_DATE_AND_TIME_CLASSES_SHOULD_NOT_BE_USED.as("no legacy dates");

    @ArchTest
    static final ArchRule every_modifier = ((OLD_DATE_AND_TIME_CLASSES_SHOULD_NOT_BE_USED).because("dropped"))
        .as("no legacy dates")
        .because("java.time replaces them")
        .allowEmptyShould(true);

    @ArchTest
    static final ArchRule not_evaluated = GeneralCodingRules.DEPRECATED_API_SHOULD_NOT_BE_USED.because("we upgrade often");

    // Incomplete code, as while typing.
    @ArchTest
    static final ArchRule without_reason = GeneralCodingRules.NO_CLASSES_SHOULD_USE_JODATIME.because();

    // The constant is ArchUnit's only when its class is.
    @ArchTest
    static final ArchRule same_names_in_project = com.example.shared.GeneralCodingRules.NO_CLASSES_SHOULD_USE_FIELD_INJECTION.because("it is ours");
}
