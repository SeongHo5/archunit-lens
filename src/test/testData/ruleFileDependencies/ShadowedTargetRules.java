package com.example.rules;

import com.example.lib.*;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

class ShadowedTargetRules {
    @ArchTest
    static final ArchRule assignable_to_base = classes().that().areNotEnums()
            .should().beAssignableTo(Base.class);
}
