package com.example.rules;

import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class StringTargetRules {
    @ArchTest
    static final ArchRule assignable_to_string_target = classes().that().areNotEnums()
            .should().beAssignableTo("com.example.targets.StringTarget");
}
