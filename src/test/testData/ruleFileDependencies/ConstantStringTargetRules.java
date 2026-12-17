package com.example.rules;

import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ConstantStringTargetRules {
    private static final String TARGETS = "com.example.targets";
    private static final String STRING_TARGET = TARGETS + ".StringTarget";

    @ArchTest
    static final ArchRule assignable_to_constant_string_target = classes().that().areNotEnums()
            .should().beAssignableTo(STRING_TARGET);
}
