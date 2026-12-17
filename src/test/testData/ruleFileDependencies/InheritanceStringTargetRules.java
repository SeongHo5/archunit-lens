package com.example.rules;

import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class InheritanceStringTargetRules {
    @ArchTest
    static final ArchRule not_assignable_to = classes().that().areNotEnums()
            .should().notBeAssignableTo("com.example.targets.StringTarget");

    @ArchTest
    static final ArchRule assignable_from = classes().that().areAssignableFrom("com.example.targets.StringTarget")
            .should().beInterfaces();

    @ArchTest
    static final ArchRule not_assignable_from = classes().that().areNotAssignableFrom("com.example.targets.StringTarget")
            .should().notBeAssignableFrom("com.example.targets.StringTarget");

    @ArchTest
    static final ArchRule be_assignable_from = classes().that().areInterfaces()
            .should().beAssignableFrom("com.example.targets.StringTarget");

    @ArchTest
    static final ArchRule not_implement = classes().that().areNotInterfaces()
            .should().notImplement("com.example.targets.StringTarget");
}
