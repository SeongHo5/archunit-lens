package com.example;

import com.example.single.Order;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClass;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.theClass;

@AnalyzeClasses(packages = "com.example.single")
class ArchitectureRules {
    @ArchTest
    static final ArchRule order_is_an_interface_or_enum = theClass(Order.class).should().beInterfaces().orShould().beEnums();

    @ArchTest
    static final ArchRule order_is_not_public = noClass("com.example.single.Order").should().bePublic();

    @ArchTest
    static final ArchRule line_is_public = theClass("com.example.single.Order$Line").should().bePublic();

    @ArchTest
    static final ArchRule line_does_not_depend_on_the_repository = noClass(Order.Line.class)
            .should().dependOnClassesThat().haveSimpleNameEndingWith("Repository");
}
