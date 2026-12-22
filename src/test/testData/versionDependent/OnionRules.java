package com.example.rules;

import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.library.Architectures.onionArchitecture;

/** An onion rule whose reason makes a copy of it, then a class rule, which reads no dependencies. */
@AnalyzeClasses(packages = "com.example")
class OnionRules {
    @ArchTest
    static final ArchRule onion = onionArchitecture()
            .domainModels("..clients..", "..domain..")
            .adapter("infrastructure", "..infrastructure..")
            .withOptionalLayers(true)
            .because("the domain is independent");

    @ArchTest
    static final ArchRule named_Service = classes().that().resideInAnyPackage("..clients..", "..domain..")
            .should().haveSimpleNameEndingWith("Service");
}
