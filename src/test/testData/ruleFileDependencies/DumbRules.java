package com.example.rules;

import com.example.targets.DumbTarget;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class DumbRules {
    @ArchTest
    static final ArchRule assignable_to_dumb_target = classes().that().areNotEnums()
            .should().beAssignableTo(DumbTarget.class);
}
