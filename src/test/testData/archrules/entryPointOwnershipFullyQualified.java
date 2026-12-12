package com.example;

import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest static final ArchRule rule = com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes().should().beInterfaces();
}
