package com.example.architecture;

import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule service_suffix = classes().that().resideInAPackage("..service..")
            .should().haveSimpleNameEndingWith("Service");

    @ArchTest
    static final ArchRule service_types = classes().that().resideInAPackage("..service..")
            .should().notBeInterfaces();

    @ArchTest
    static final ArchRule service_methods = methods().that()
            .areDeclaredInClassesThat().resideInAPackage("..service..")
            .should().beStatic();

    @ArchTest
    static final ArchRule no_system_out = noClasses()
            .should().accessField(java.lang.System.class, "out");

    @ArchTest
    static final ArchRule service_dependencies = noClasses().that().resideInAPackage("..service..")
            .should().dependOnClassesThat().resideInAPackage("..infrastructure..");
}
