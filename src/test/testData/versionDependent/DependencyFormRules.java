package com.example.rules;

import com.example.infrastructure.InfraGateway;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/** One rule of each dependency and access form and an exact call rule, then a class rule and a method rule, which read no dependencies. */
@AnalyzeClasses(packages = "com.example")
class DependencyFormRules {
    @ArchTest
    static final ArchRule no_dependency = noClasses().that().resideInAPackage("..clients..")
            .should().dependOnClassesThat().resideInAPackage("..infrastructure..");

    @ArchTest
    static final ArchRule no_access = noClasses().that().resideInAPackage("..clients..")
            .should().accessClassesThat().resideInAPackage("..infrastructure..");

    @ArchTest
    static final ArchRule only_dependency = classes().that().resideInAPackage("..clients..")
            .should().onlyDependOnClassesThat().resideOutsideOfPackage("..infrastructure..");

    @ArchTest
    static final ArchRule only_access = classes().that().resideInAPackage("..clients..")
            .should().onlyAccessClassesThat().resideOutsideOfPackage("..infrastructure..");

    @ArchTest
    static final ArchRule no_report = noClasses().should().callMethod(InfraGateway.class, "report");

    @ArchTest
    static final ArchRule named_Service = classes().that().resideInAPackage("..clients..")
            .should().haveSimpleNameEndingWith("Service");

    @ArchTest
    static final ArchRule static_run = methods().that().haveName("run").should().beStatic();
}
