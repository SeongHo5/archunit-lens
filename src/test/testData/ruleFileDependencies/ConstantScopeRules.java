package com.rules;

import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

@AnalyzeClasses(packages = ScopeConstants.ROOT)
class ConstantScopeRules {
    @ArchTest
    static final ArchRule scoped_interfaces = classes().should().beInterfaces();
}
