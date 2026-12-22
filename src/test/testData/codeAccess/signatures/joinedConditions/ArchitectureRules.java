package com.example;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest static final ArchRule mixed_accesses = noClasses().should()
            .callMethod(org.slf4j.Logger.class, "error", java.lang.String.class, java.lang.Throwable.class)
            .andShould().callConstructor(org.springframework.data.domain.PageImpl.class, java.util.List.class)
            .orShould().callMethod(org.slf4j.Logger.class, "info", java.lang.String.class, java.lang.Throwable.class);
}
