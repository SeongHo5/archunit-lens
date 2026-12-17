package com.example.rules;

import com.example.foreign.ForeignMarker;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class SecondForeignTargetRules {
    @ArchTest
    static final ArchRule interfaces_assignable_to_foreign_marker = classes().that().areInterfaces()
            .should().beAssignableTo(ForeignMarker.class);
}
