package com.example.rules;

import com.example.movable.MovableTarget;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class MovableTargetRules {
    @ArchTest
    static final ArchRule assignable_to_movable_target = classes().that().areNotEnums()
            .should().beAssignableTo(MovableTarget.class);
}
