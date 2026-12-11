package com.example.rules;

import com.example.foreign.ForeignMarker;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

class ForeignTargetRules {
    @ArchTest
    static final ArchRule assignable_to_foreign_marker = classes().that().areNotEnums()
            .should().beAssignableTo(ForeignMarker.class);
}
