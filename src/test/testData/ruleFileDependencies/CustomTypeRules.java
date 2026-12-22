package com.example.rules;

import com.example.types.CustomRule;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class CustomTypeRules {
    @ArchTest
    static final CustomRule custom = classes().should().haveSimpleNameEndingWith("Service");

    @ArchTest
    static final ArchRule live = classes().that().resideInAPackage("..service..")
            .should().haveSimpleNameEndingWith("Service");
}
