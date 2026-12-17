package com.example.rules;

import com.tngtech.archunit.junit.ArchIgnore;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class MixedRules {
    @ArchTest
    static final ArchRule evaluated = classes().should().beInterfaces();

    @ArchTest
    void method_rule(Object classes) {}

    @ArchIgnore
    @ArchTest
    static final ArchRule ignored_rule = classes().should().beInterfaces();
}
