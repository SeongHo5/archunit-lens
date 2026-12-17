package com.example;

import com.example.lib.Res;
import com.example.lib.SubRes;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest static final ArchRule no_Res_close = noClasses().should().callMethod(Res.class, "close");
    @ArchTest static final ArchRule no_SubRes_close = noClasses().should().callMethod(SubRes.class, "close");
    @ArchTest static final ArchRule no_AutoCloseable_close = noClasses().should().callMethod(AutoCloseable.class, "close");
}
