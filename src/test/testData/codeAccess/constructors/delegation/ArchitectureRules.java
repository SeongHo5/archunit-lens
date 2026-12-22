package com.example;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest static final ArchRule exact_constructor_delegation = noClasses().should()
            .callConstructor(org.example.ChildRecord.class, java.lang.String.class)
            .orShould().callConstructor(java.lang.Exception.class, java.lang.String.class);
}
