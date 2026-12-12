package com.example.rules;

import com.example.extra.ExtraTarget;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class RootTargetRules {
    @ArchTest
    static final ArchRule assignable_to_extra_target = classes().that().areNotEnums()
            .should().beAssignableTo(ExtraTarget.class);
}
