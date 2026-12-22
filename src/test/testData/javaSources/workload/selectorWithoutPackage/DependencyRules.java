package com.example.rules;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "com.example") class DependencyRules {
    @ArchTest static final ArchRule services = noClasses().that().haveSimpleNameEndingWith("Service").should()
            .dependOnClassesThat().resideInAPackage("..infra..");
}
