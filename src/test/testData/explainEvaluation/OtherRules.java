package com.other.rules;

import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

@AnalyzeClasses(packages = "com.other")
class OtherRules {
    @ArchTest
    static final ArchRule other_classes_are_interfaces = classes().should().beInterfaces();
}
