package com.example.rules;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class AccessRules {
    @ArchTest static final ArchRule accesses = noClasses().that().resideInAPackage("..access..").should()
            .accessClassesThat().resideInAPackage("..infra1x1..");
    @ArchTest static final ArchRule dependencies = noClasses().that().resideInAPackage("..depend..").should()
            .dependOnClassesThat().resideInAPackage("..infra1x1..");
}
