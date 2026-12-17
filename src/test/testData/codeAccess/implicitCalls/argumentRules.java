package com.example;

import com.example.lib.Base;
import com.example.lib.Util;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest static final ArchRule no_value_and_other = noClasses().should().callMethod(Util.class, "value")
            .andShould().callMethod(Util.class, "other");
    @ArchTest static final ArchRule no_Base_constructor_and_value = noClasses().should().callConstructor(Base.class)
            .andShould().callMethod(Util.class, "value");
}
