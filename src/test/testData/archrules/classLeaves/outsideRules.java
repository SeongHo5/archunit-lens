package com.example;

import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    private static final String[] SHARED_PACKAGES = {"..shared..", "..common.."};

    @ArchTest
    static final ArchRule only_internal_classes_are_helpers = classes()
            .that().resideOutsideOfPackage("..internal..").and().resideInAPackage("com.example.place..")
            .should().haveSimpleNameNotEndingWith("Helper");

    @ArchTest
    static final ArchRule helpers_reside_outside_shared_packages = classes()
            .that().haveSimpleNameEndingWith("Helper").and().resideInAPackage("com.example.place..")
            .should().resideOutsideOfPackages(SHARED_PACKAGES);

    @ArchTest
    static final ArchRule place_classes_reside_deeper = classes()
            .that().resideInAPackage("com.example.place..")
            .should().resideOutsideOfPackage("com.example.place.(*)");
}
