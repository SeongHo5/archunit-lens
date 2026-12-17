package com.example.rules;

import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noFields;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest static final ArchRule only_interfaces = classes().that().resideInAPackage("com.example.suppression")
            .should().beInterfaces();
    @ArchTest static final ArchRule no_deprecated_fields = noFields().that().areDeclaredInClassesThat()
            .resideInAPackage("com.example.suppression").should().beAnnotatedWith(Deprecated.class);
}
