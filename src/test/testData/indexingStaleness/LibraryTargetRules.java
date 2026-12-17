package com.example.rules;

import com.example.lib.LibraryTarget;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class LibraryTargetRules {
    @ArchTest
    static final ArchRule assignable_to_library_target = classes().that().areNotEnums()
            .should().beAssignableTo(LibraryTarget.class);
}
