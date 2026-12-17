package com.example;

import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule nested_classes_are_member_classes = classes()
            .that().areNestedClasses().and().resideInAPackage("..position..")
            .should().beMemberClasses();

    @ArchTest
    static final ArchRule classes_are_not_inner = classes()
            .that().resideInAPackage("..position..")
            .should().notBeInnerClasses();

    @ArchTest
    static final ArchRule named_classes_are_top_level = classes()
            .that().areNotAnonymousClasses().and().resideInAPackage("..position..")
            .should().beTopLevelClasses();
}
