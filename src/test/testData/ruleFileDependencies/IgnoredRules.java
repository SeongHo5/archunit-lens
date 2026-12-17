package com.example.rules;

import com.tngtech.archunit.junit.ArchIgnore;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class IgnoredRules {
    @ArchIgnore
    @ArchTest
    static final ArchRule ignored_rule = classes().should().beInterfaces();

    @ArchTest
    static final ArchRule active_rule = classes().should().beInterfaces();
}
