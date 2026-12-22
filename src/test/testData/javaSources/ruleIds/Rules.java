package com.example.rules;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") public class Rules {
    @ArchTest
    static final ArchRule rule = classes().should().beEnums();

    @ArchTest
    static void rule(JavaClasses classes) {
    }
}
