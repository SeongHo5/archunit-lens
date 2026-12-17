package com.example;

import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule nothing_is_assignable_to_Object = classes()
            .that().resideInAPackage("..objects..")
            .should().notBeAssignableTo(Object.class);

    @ArchTest
    static final ArchRule Object_subtypes_end_with_X = classes()
            .that().areAssignableTo(Object.class).and().resideInAPackage("..objects..")
            .should().haveSimpleNameEndingWith("X");
}
