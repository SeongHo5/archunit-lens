package com.example.rules;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.junit.ArchIgnore;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class IgnoredMemberRules {
    @ArchIgnore
    @ArchTest
    static void ignored_method(JavaClasses classes) {
    }

    @ArchIgnore
    @ArchTest
    ArchRule ignored_instance_field = classes().should().haveSimpleNameEndingWith("Service");

    @ArchTest
    static void active_method(JavaClasses classes) {
    }
}

@ArchIgnore
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class IgnoredMethodClass {
    @ArchTest
    static void ignored_by_class(JavaClasses classes) {
    }

    @ArchTest
    final ArchRule ignored_instance_by_class = classes().should().haveSimpleNameEndingWith("Service");
}
