package com.example;

import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.Priority;
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    private static final ArchRuleDefinition.Creator HIGH_PRIORITY = ArchRuleDefinition.priority(Priority.HIGH);

    private static ArchRuleDefinition.Creator priority(Priority priority) { return ArchRuleDefinition.priority(priority); }
    private static Object all(Object transformer) { return null; }
    private static Object no(Object transformer) { return null; }
    private static Object noClass(String name) { return null; }
    private static Object noMembers() { return null; }
    private static Object noCodeUnits() { return null; }
    private static Object noConstructors() { return null; }

    @ArchTest static final ArchRule priority_helper = priority(Priority.HIGH).classes().should().beInterfaces();
    @ArchTest static final ArchRule creator_field = HIGH_PRIORITY.classes().should().beInterfaces();
    @ArchTest static final ArchRule all_helper = all(null).should().beInterfaces();
    @ArchTest static final ArchRule no_helper = no(null).should().beInterfaces();
    @ArchTest static final ArchRule no_class_helper = noClass("com.example.Order").should().beInterfaces();
    @ArchTest static final ArchRule no_members_helper = noMembers().should().beStatic();
    @ArchTest static final ArchRule no_code_units_helper = noCodeUnits().should().beStatic();
    @ArchTest static final ArchRule no_constructors_helper = noConstructors().should().bePrivate();
}
