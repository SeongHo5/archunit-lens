package com.example.rules;

import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ReasonRules {
    @ArchTest
    static final ArchRule services_are_named = classes().that().resideInAPackage("..service..")
            .should().haveSimpleNameEndingWith("Service")
            .because("Why: " + Reasons.SERVICES);
}
