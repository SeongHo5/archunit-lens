package com.example;

import com.example.member.Audited;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.codeUnits;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.constructors;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.fields;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.members;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noCodeUnits;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noConstructors;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noFields;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noMembers;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noMethods;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "com.example.member") class ArchitectureRules {
    // The two acceptance examples of issue #159.
    @ArchTest
    static final ArchRule api_methods_are_public = methods()
            .that().areDeclaredInClassesThat().resideInAPackage("..api..")
            .should().bePublic();

    @ArchTest
    static final ArchRule domain_fields_are_private = fields()
            .that().areDeclaredInClassesThat().resideInAPackage("..domain..")
            .should().bePrivate();

    // One rule of each subject and polarity.
    @ArchTest
    static final ArchRule members_are_not_protected = members()
            .that().areDeclaredInClassesThat().resideInAPackage("..subject..")
            .should().notBeProtected();

    @ArchTest
    static final ArchRule no_member_is_named_open = noMembers()
            .that().areDeclaredInClassesThat().resideInAPackage("..subject..")
            .should().haveName("open");

    @ArchTest
    static final ArchRule fields_are_final_or_static = fields()
            .that().areDeclaredInClassesThat().resideInAPackage("..subject..")
            .should().beFinal().orShould().beStatic();

    @ArchTest
    static final ArchRule no_field_is_public = noFields()
            .that().areDeclaredInClassesThat().resideInAPackage("..subject..")
            .should().bePublic();

    @ArchTest
    static final ArchRule code_units_are_not_private = codeUnits()
            .that().areDeclaredInClassesThat().resideInAPackage("..subject..")
            .should().notBePrivate();

    @ArchTest
    static final ArchRule no_code_unit_returns_String = noCodeUnits()
            .that().areDeclaredInClassesThat().resideInAPackage("..subject..")
            .should().haveRawReturnType(String.class);

    @ArchTest
    static final ArchRule methods_are_static_or_named_run = methods()
            .that().areDeclaredInClassesThat().resideInAPackage("..subject..")
            .should().beStatic().orShould().haveNameMatching("run.*");

    @ArchTest
    static final ArchRule no_method_is_final_and_public = noMethods()
            .that().areDeclaredInClassesThat().resideInAPackage("..subject..")
            .should().beFinal().andShould().bePublic();

    @ArchTest
    static final ArchRule constructors_are_public_or_private = constructors()
            .that().areDeclaredInClassesThat().resideInAPackage("..subject..")
            .should().bePublic().orShould().bePrivate();

    @ArchTest
    static final ArchRule no_constructor_is_public = noConstructors()
            .that().areDeclaredInClassesThat().resideInAPackage("..subject..")
            .should().bePublic();

    // Members without a declaration of their own, and static initializer blocks.
    @ArchTest
    static final ArchRule implicit_code_units_are_public = codeUnits()
            .that().areDeclaredInClassesThat().resideInAPackage("..implicit..")
            .should().bePublic();

    @ArchTest
    static final ArchRule implicit_members_are_public = members()
            .that().areDeclaredInClassesThat().resideInAPackage("..implicit..")
            .should().bePublic();

    // Annotations, with a condition that a removed annotation satisfies and one that it does not.
    @ArchTest
    static final ArchRule members_are_audited = members()
            .that().areDeclaredInClassesThat().resideInAPackage("..annotated..")
            .should().beAnnotatedWith(Audited.class);

    @ArchTest
    static final ArchRule no_member_is_audited = noMembers()
            .that().areDeclaredInClassesThat().resideInAPackage("..annotated..")
            .should().beAnnotatedWith(Audited.class);
}
