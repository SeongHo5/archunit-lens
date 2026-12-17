package com.example.rules;

import com.tngtech.archunit.core.domain.JavaClasses;
// The fixture directories do not match the package, so the import resolves the included class.
import com.example.rules.LibraryRules;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.junit.ArchTests;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.syntax.elements.ClassesShouldConjunction;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

// Every metadata-only member below selects the same classes as live_rule, so a member that became live would add a
// warning on a service class whose name does not end with "Service".
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class DeclarationShapeRules {
    private static final boolean STRICT = true;

    @ArchTest
    static final ArchRule live_rule = classes().that().resideInAPackage("..service..")
            .should().haveSimpleNameEndingWith("Service");

    private static final ArchRule SHARED_RULE = classes().that().resideInAPackage("..service..")
            .should().haveSimpleNameEndingWith("Service");

    // A predefined rule of ArchUnit is no plain reference; PredefinedRuleDiscoveryTest covers those.
    @ArchTest
    static final ArchRule reference_initializer = SHARED_RULE;

    @ArchTest
    static ArchRule not_final = classes().that().resideInAPackage("..service..")
            .should().haveSimpleNameEndingWith("Service");

    @ArchTest
    final ArchRule not_static = classes().that().resideInAPackage("..service..")
            .should().haveSimpleNameEndingWith("Service");

    @ArchTest
    static final ClassesShouldConjunction arch_rule_subtype = classes().that().resideInAPackage("..service..")
            .should().haveSimpleNameEndingWith("Service");

    @ArchTest
    static final ArchTests rule_library = ArchTests.in(LibraryRules.class);

    @ArchTest
    static void method_rule(JavaClasses classes) {
        classes().that().resideInAPackage("..service..").should().haveSimpleNameEndingWith("Service").check(classes);
    }

    @ArchTest
    static final ArchRule cast_initializer = (ArchRule) classes().that().resideInAPackage("..service..")
            .should().haveSimpleNameEndingWith("Service");

    @ArchTest
    static final ArchRule conditional_initializer = STRICT
            ? classes().that().resideInAPackage("..service..").should().haveSimpleNameEndingWith("Service")
            : classes().that().resideInAPackage("..service..").should().haveSimpleNameEndingWith("Svc");

    @ArchTest
    static final ArchRule no_initializer;

    static {
        no_initializer = classes().that().resideInAPackage("..service..").should().haveSimpleNameEndingWith("Service");
    }

    @ArchTest
    static final Object not_an_arch_rule_type = classes().that().resideInAPackage("..service..")
            .should().haveSimpleNameEndingWith("Service");

    @ArchTest
    static final ArchRule other_initializer = null;
}
