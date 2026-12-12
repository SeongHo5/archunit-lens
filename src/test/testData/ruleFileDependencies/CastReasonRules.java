package com.example.rules;

import com.example.reasons.CastReasons;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class CastReasonRules {
    @ArchTest
    static final ArchRule services_are_named = classes().that().resideInAPackage("..service..")
            .should().haveSimpleNameEndingWith("Service")
            .because((String) CastReasons.SERVICES);
}
