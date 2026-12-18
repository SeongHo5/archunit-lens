package com.example;

import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.Priority;
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition;

import static com.tngtech.archunit.lang.Priority.LOW;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.priority;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest static final ArchRule qualified = ArchRuleDefinition.priority(Priority.HIGH).classes().should().beInterfaces();
    @ArchTest static final ArchRule imported = priority(LOW).classes().should().beInterfaces();
    @ArchTest static final ArchRule fully_qualified = com.tngtech.archunit.lang.syntax.ArchRuleDefinition
            .priority(com.tngtech.archunit.lang.Priority.MEDIUM).classes().should().beInterfaces();
}
