package com.example;

import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule classes_are_assignable_from_Same = classes()
            .that().resideInAPackage("..dup..")
            .should().beAssignableFrom("com.example.dup.Same");
}
