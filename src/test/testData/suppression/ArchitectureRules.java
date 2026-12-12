package com.example.rules;

import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

class ArchitectureRules {
    @ArchTest static final ArchRule no_forbidden_dependency = noClasses().that().resideInAPackage("com.example.suppression..")
            .should().dependOnClassesThat().resideInAPackage("com.example.forbidden");
}
