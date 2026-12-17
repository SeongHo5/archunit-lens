package com.example;

import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    private static final String NAME = "Order";

    @ArchTest
    static final ArchRule names_start_with_Order = classes()
            .that().resideInAPackage("..names..")
            .should().haveSimpleNameStartingWith("Order");

    @ArchTest
    static final ArchRule names_are_not_Helper = classes()
            .that().resideInAPackage("..names..")
            .should().notHaveSimpleName("Helper");

    @ArchTest
    static final ArchRule servlets_contain_Service = classes()
            .that().haveSimpleNameContaining("Serv").and().doNotHaveSimpleName("OrderLine")
            .should().haveSimpleNameContaining("Service");

    @ArchTest
    static final ArchRule dynamic_name = classes()
            .that().resideInAPackage("..names..")
            .should().haveSimpleName(NAME);
}
