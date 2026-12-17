package com.example.rules;

import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import java.util.concurrent.TimeUnit;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest static final ArchRule no_seconds = noClasses().should().accessField(TimeUnit.class, "SECONDS");
    @ArchTest static final ArchRule no_max_value = noClasses().should().accessField(Integer.class, "MAX_VALUE");
}
