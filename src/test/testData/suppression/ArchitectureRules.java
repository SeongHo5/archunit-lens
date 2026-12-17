package com.example.rules;

import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest static final ArchRule no_forbidden_dependency = noClasses().that().resideInAPackage("com.example.suppression..")
            .should().dependOnClassesThat().resideInAPackage("com.example.forbidden");
    @ArchTest static final ArchRule convention_suffix = classes().that().resideInAPackage("com.example.suppression.convention")
            .should().haveSimpleNameEndingWith("Thing");
    @ArchTest static final ArchRule commented_suffix = classes().that().resideInAPackage("com.example.suppression.commented")
            .should().haveSimpleNameEndingWith("Thing");
}
