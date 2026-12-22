package com.example.rules;

import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.library.Architectures.layeredArchitecture;

/** A layer rule, then a class rule, which reads no dependencies. */
@AnalyzeClasses(packages = "com.example")
class LayerRules {
    @ArchTest
    static final ArchRule layers = layeredArchitecture().consideringOnlyDependenciesInLayers()
            .layer("Clients").definedBy("..clients..", "..domain..")
            .layer("Infrastructure").definedBy("..infrastructure..")
            .whereLayer("Infrastructure").mayNotBeAccessedByAnyLayer();

    @ArchTest
    static final ArchRule named_Service = classes().that().resideInAnyPackage("..clients..", "..domain..")
            .should().haveSimpleNameEndingWith("Service");
}
