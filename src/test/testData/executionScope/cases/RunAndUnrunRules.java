package com.example;

import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class RunRules {
    @ArchTest
    static final ArchRule run_rule = classes().that().resideInAPackage("..service..").should().haveSimpleNameEndingWith("Service");
}

class UnrunRules {
    @ArchTest
    static final ArchRule unrun_rule = classes().that().resideInAPackage("..service..").should().haveSimpleNameEndingWith("Service");
}
