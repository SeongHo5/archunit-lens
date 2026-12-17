package com.example.rules;

import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ConstantSuffixRules {
    @ArchTest
    static final ArchRule controllers = classes().that().resideInAPackage(SuffixConstants.CONTROLLERS)
            .should().haveSimpleNameEndingWith(SuffixConstants.SUFFIX);
}
