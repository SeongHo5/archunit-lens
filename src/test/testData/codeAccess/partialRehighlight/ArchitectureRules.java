package com.example;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

@AnalyzeClasses(packages = "")
class ArchitectureRules {
    @ArchTest static final ArchRule no_open_and_close = noClasses().should()
            .callMethod(com.example.gateway.Gateway.class, "open")
            .andShould().callMethod(com.example.gateway.Gateway.class, "close");
}
