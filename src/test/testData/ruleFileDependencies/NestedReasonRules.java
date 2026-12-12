package com.example.rules;

import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import static com.example.reasons.Outer.Inner.REASON;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class NestedReasonRules {
    @ArchTest
    static final ArchRule interfaces = classes().should().beInterfaces().because(REASON);
}
