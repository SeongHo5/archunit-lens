package com.rules;

import com.allowed.domain.ScopeAnchor;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

@AnalyzeClasses(packagesOf = ScopeAnchor.class)
class PackagesOfScopeRules {
    @ArchTest
    static final ArchRule scoped_interfaces = classes().should().beInterfaces();
}
