package com.example.rules;

import com.example.reasons.Reasons;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class QualifiedReasonRules {
    @ArchTest
    static final ArchRule interfaces = classes().should().beInterfaces().because(Reasons.REASON);
}
