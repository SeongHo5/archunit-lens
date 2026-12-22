package com.example.rules;

import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

@AnalyzeClasses(packages = "com.example")
class ArrayVisibilityRules {
    @ArchTest
    static final ArchRule no_access_to_package_private = noClasses().that().haveSimpleName("PartsClient")
            .should().accessClassesThat().arePackagePrivate();

    @ArchTest
    static final ArchRule no_access_to_public = noClasses().that().haveSimpleName("PartsClient")
            .should().accessClassesThat().arePublic();
}
