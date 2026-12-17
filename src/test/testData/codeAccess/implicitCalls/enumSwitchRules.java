package com.example;

import com.example.lib.Color;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest static final ArchRule no_RED = noClasses().should().accessField(Color.class, "RED");
    @ArchTest static final ArchRule no_ordinal = noClasses().should().callMethod(Color.class, "ordinal");
    @ArchTest static final ArchRule no_values = noClasses().should().callMethod(Color.class, "values");
}
