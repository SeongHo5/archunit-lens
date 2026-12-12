package com.example.rules;

import com.example.lib.*;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class InheritedRootRules extends Base {
    @ArchTest
    static final ArchRule interfaces = classes().should().beInterfaces();
}
