package com.example;

import com.example.infrastructure.Infra;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest static final ArchRule no_enabled = noClasses().should().callMethod(Infra.class, "enabled");
    @ArchTest static final ArchRule no_level = noClasses().should().accessField(Infra.class, "level");
    @ArchTest static final ArchRule no_constructor = noClasses().should().callConstructor(Infra.class);
    @ArchTest static final ArchRule no_enabled_and_level = noClasses().should().callMethod(Infra.class, "enabled")
            .andShould().accessField(Infra.class, "level");
}
