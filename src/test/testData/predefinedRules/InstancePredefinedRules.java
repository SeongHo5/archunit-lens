package com.example.rules;

import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.library.GeneralCodingRules;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "com.example") class InstancePredefinedRules {
    @ArchTest
    final ArchRule instance_jodatime = GeneralCodingRules.NO_CLASSES_SHOULD_USE_JODATIME;

    @ArchTest
    final ArchRule instance_with_reason = GeneralCodingRules.NO_CLASSES_SHOULD_USE_JODATIME.because("we use java.time");
}
