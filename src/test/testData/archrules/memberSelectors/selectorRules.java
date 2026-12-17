package com.example;

import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.constructors;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noFields;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noMethods;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "com.example.sel") class ArchitectureRules {
    // The example of issue #166.
    @ArchTest
    static final ArchRule no_public_static_setters = noMethods()
            .that().areStatic().and().haveNameMatching("set.*")
            .should().bePublic();

    @ArchTest
    static final ArchRule public_constructors_are_private = constructors()
            .that().areDeclaredInClassesThat().resideInAPackage("..sel.ctor..").and().arePublic()
            .should().bePrivate();

    @ArchTest
    static final ArchRule int_constructors_are_private = constructors()
            .that().areDeclaredInClassesThat().resideInAPackage("..sel.ctor..").and().haveRawParameterTypes(int.class)
            .should().bePrivate();

    @ArchTest
    static final ArchRule temporary_string_fields_are_not_public = noFields()
            .that().haveNameStartingWith("tmp").and().haveRawType(String.class).and().areNotDeclaredIn(com.example.sel.field.Excluded.class)
            .should().bePublic();

    @ArchTest
    static final ArchRule repository_deletions_are_not_public = noMethods()
            .that().areDeclaredInClassesThat().haveSimpleNameEndingWith("Repo")
            .or().areDeclaredInClassesThat().areInterfaces()
            .and().haveNameContaining("delete")
            .should().bePublic();

    // Metadata only: the type argument does not resolve.
    @ArchTest
    static final ArchRule missing_return_type = noMethods()
            .that().haveRawReturnType(com.example.Missing.class)
            .should().bePublic();
}
