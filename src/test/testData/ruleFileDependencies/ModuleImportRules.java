package com.example.rules;

import module java.base;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ModuleImportRules {
    private static final String[] PACKAGES = {"..util.."};

    @ArchTest
    static final ArchRule util_records = classes().that().resideInAnyPackage(PACKAGES)
            .should().beRecords();
}
