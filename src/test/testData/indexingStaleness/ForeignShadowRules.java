package com.example.rules;

import com.example.model.*;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ForeignShadowRules {
    @ArchTest
    static final ArchRule assignable_to_entity = classes().that().areNotEnums()
            .should().beAssignableTo(Entity.class);
}
