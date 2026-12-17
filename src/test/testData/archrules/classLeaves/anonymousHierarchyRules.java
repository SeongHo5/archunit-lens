package com.example;

import com.example.anon.Port;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule anonymous_classes_implement_Port = classes()
            .that().areAnonymousClasses().and().resideInAPackage("..anon..")
            .should().implement(Port.class);

    @ArchTest
    static final ArchRule anonymous_classes_are_Ports = classes()
            .that().areAnonymousClasses().and().resideInAPackage("..anon..")
            .should().beAssignableTo(Port.class);
}
