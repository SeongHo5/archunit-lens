package com.example.rules;

import com.tngtech.archunit.core.domain.JavaModifier;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import com.example.domain.DomainAnchor;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

@AnalyzeClasses(packagesOf = DomainAnchor.class)
class ArchitectureRules {
    @ArchTest static final ArchRule types_are_final = classes().should().haveModifier(JavaModifier.FINAL)
            .because("Domain types are closed.");
    @ArchTest static final ArchRule domain_is_independent = noClasses().that().resideInAPackage("com.example.domain")
            .should().dependOnClassesThat().resideInAPackage("com.example.infra");
    @ArchTest static final ArchRule forged_roots_stay_unsupported = com.example.fake.ArchRuleDefinition.classes()
            .should().beInterfaces();
}
