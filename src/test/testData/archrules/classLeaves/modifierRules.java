package com.example;

import com.tngtech.archunit.core.domain.JavaModifier;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule nested_classes_are_private = classes()
            .that().areNestedClasses().and().resideInAPackage("..access..")
            .should().bePrivate();

    @ArchTest
    static final ArchRule static_classes_are_final = classes()
            .that().haveModifier(JavaModifier.STATIC).and().resideInAPackage("..access..")
            .should().haveModifier(JavaModifier.FINAL);

    @ArchTest
    static final ArchRule abstract_classes_are_public = classes()
            .that().haveModifier(JavaModifier.ABSTRACT).and().resideInAPackage("..access..")
            .should().bePublic();

    @ArchTest
    static final ArchRule field_modifier = classes()
            .that().resideInAPackage("..access..")
            .should().haveModifier(JavaModifier.VOLATILE);
}
