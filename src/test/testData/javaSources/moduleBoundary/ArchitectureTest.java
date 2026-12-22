package com.example.arch;

import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

@AnalyzeClasses(packages = "com.example.target")
public class ArchitectureTest {
    @ArchTest
    static final ArchRule must_be_interfaces = classes().should().beInterfaces();
}
