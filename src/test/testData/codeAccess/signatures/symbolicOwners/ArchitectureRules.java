package com.example;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest static final ArchRule exact_owners = noClasses().should()
            .callMethod(java.lang.Throwable.class, "printStackTrace")
            .orShould().callMethod(com.example.TraceSupport.class, "staticTrace")
            .orShould().callMethod(java.lang.System.class, "lineSeparator");
    @ArchTest static final ArchRule enclosing_owner = noClasses().should()
            .callMethod(com.example.StaticOwnerCalls.class, "staticTrace");
}
