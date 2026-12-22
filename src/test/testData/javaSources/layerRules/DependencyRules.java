package com.example.rules;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class DependencyRules {
    @com.tngtech.archunit.junit.ArchTest static final com.tngtech.archunit.lang.ArchRule no_mode =
        noClasses().should().dependOnClassesThat().haveSimpleName("Mode");
}
