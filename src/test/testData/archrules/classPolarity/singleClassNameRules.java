package com.example;

import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClass;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.theClass;

@AnalyzeClasses(packages = "com.example")
class ArchitectureRules {
    private static final String CONSTANT_TARGET = "com.example.ConstantTarget";

    @ArchTest
    static final ArchRule literal = theClass(LiteralTarget.class).should().haveSimpleNameEndingWith("Service");

    @ArchTest
    static final ArchRule negative_literal = noClass(NegativeLiteralTarget.class).should().haveSimpleNameNotEndingWith("Service");

    @ArchTest
    static final ArchRule name = theClass("com.example.NamedTarget").should().haveSimpleNameEndingWith("Service");

    @ArchTest
    static final ArchRule negative_name = noClass("com.example.NegativeNamedTarget").should().haveSimpleNameNotEndingWith("Service");

    @ArchTest
    static final ArchRule constant = theClass(CONSTANT_TARGET).should().haveSimpleNameEndingWith("Service");
}
