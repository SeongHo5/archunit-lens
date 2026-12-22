package com.example;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest static final ArchRule callers_do_not_use_example = noClasses()
            .that().resideInAPackage("com.example.callers..")
            .should().dependOnClassesThat().resideInAPackage("org.example..");
}
