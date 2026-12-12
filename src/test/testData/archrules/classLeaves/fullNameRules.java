package com.example;

import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule names_are_member_chains = classes()
            .that().resideInAPackage("..fullname..")
            .should().haveNameMatching("com\\.example\\.fullname\\.Shipment(\\$[A-Z]\\w*)*");

    @ArchTest
    static final ArchRule Item_is_the_member_of_Shipment = classes()
            .that().haveSimpleName("Item")
            .should().haveFullyQualifiedName("com.example.fullname.Shipment$Item");

    @ArchTest
    static final ArchRule nested_classes_are_not_Shipment_Item = classes()
            .that().haveNameMatching(".*\\$.*").and().resideInAPackage("..fullname..")
            .should().notHaveFullyQualifiedName("com.example.fullname.Shipment$Item");

    @ArchTest
    static final ArchRule invalid_pattern = classes()
            .that().resideInAPackage("..fullname..")
            .should().haveNameMatching("[");
}
