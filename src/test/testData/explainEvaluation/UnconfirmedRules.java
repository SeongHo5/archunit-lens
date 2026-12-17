package com.example.rules;

import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

class UnconfirmedRules {
    @ArchTest
    static final ArchRule classes_are_interfaces = classes().should().beInterfaces();
}
