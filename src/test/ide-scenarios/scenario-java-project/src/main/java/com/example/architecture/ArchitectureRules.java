package com.example.architecture;

import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

@AnalyzeClasses(packages = "com.example")
class ArchitectureRules {
    @ArchTest
    static final ArchRule services_should_end_with_service =
            classes().that().resideInAPackage("..service..")
                    .should().haveSimpleNameEndingWith("Service");

    @ArchTest
    static final ArchRule handlers_should_end_with_handler =
            classes().that().resideInAPackage("..handler..")
                    .should().haveSimpleNameEndingWith("Handler");
}
