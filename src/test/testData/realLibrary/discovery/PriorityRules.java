package com.example.rules;

import com.example.domain.DomainAnchor;
import com.tngtech.archunit.core.domain.JavaModifier;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.Priority;
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.priority;

@AnalyzeClasses(packagesOf = DomainAnchor.class)
class PriorityRules {
    private static final ArchRuleDefinition.Creator HIGH_PRIORITY = ArchRuleDefinition.priority(Priority.HIGH);

    @ArchTest static final ArchRule types_are_final = priority(Priority.HIGH).classes().should().haveModifier(JavaModifier.FINAL);
    @ArchTest static final ArchRule domain_is_independent = ArchRuleDefinition.priority(Priority.LOW).noClasses()
            .that().resideInAPackage("com.example.domain")
            .should().dependOnClassesThat().resideInAPackage("com.example.infra");
    @ArchTest static final ArchRule creator_field_stays_unsupported = HIGH_PRIORITY.classes()
            .should().haveModifier(JavaModifier.FINAL);
}
