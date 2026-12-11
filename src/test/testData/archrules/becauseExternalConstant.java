package com.rules;

import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

class ArchitectureRules {
    @ArchTest
    static final ArchRule services_are_named = classes().that().resideInAPackage("..service..")
            .should().haveSimpleNameEndingWith("Service")
            .because(ReasonConstants.SERVICES)
            .allowEmptyShould(true);
}
