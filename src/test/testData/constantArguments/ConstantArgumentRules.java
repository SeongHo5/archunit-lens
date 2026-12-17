package com.example.rules;

import com.example.shared.Layers;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/** Every `*_constant` rule must parse to the same rule as its `*_literal` twin. */
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ConstantArgumentRules {
    private static final String DOMAIN = "..domain..";
    private static final String ENTITY = "Entity";
    private static final String BASE = "com.example";
    private static final String IMPL_PATTERN = ".*" + "Impl";
    private static final String UTIL = ("..util..");
    private static final String OUT = "out";

    // Same-class constants
    @ArchTest static final ArchRule same_class_literal = classes().that().resideInAPackage("..domain..")
            .should().haveSimpleNameEndingWith("Entity");
    @ArchTest static final ArchRule same_class_constant = classes().that().resideInAPackage(DOMAIN)
            .should().haveSimpleNameEndingWith(ENTITY);

    // Constants of another class
    @ArchTest static final ArchRule other_class_literal = classes().that().resideInAPackage("..web..")
            .should().haveSimpleNameEndingWith("Controller");
    @ArchTest static final ArchRule other_class_constant = classes().that().resideInAPackage(Layers.WEB)
            .should().haveSimpleNameEndingWith(Layers.CONTROLLER_SUFFIX);

    // Concatenations of constants, in a package dependency ban
    @ArchTest static final ArchRule concatenation_literal = noClasses().that().resideInAPackage("com.example.service..")
            .should().dependOnClassesThat().resideInAnyPackage("com.example.web..", "com.example.persistence..");
    @ArchTest static final ArchRule concatenation_constant = noClasses().that().resideInAPackage(BASE + ".service..")
            .should().dependOnClassesThat().resideInAnyPackage(Layers.BASE + ".web..", Layers.PERSISTENCE);

    // A regular expression
    @ArchTest static final ArchRule pattern_literal = classes().that().haveNameMatching(".*Impl")
            .should().resideInAPackage("..internal..");
    @ArchTest static final ArchRule pattern_constant = classes().that().haveNameMatching(IMPL_PATTERN)
            .should().resideInAPackage("..internal..");

    // A String that names a type
    @ArchTest static final ArchRule type_name_literal = classes().that().resideInAPackage("..domain..")
            .should().beAnnotatedWith("com.example.shared.Entity");
    @ArchTest static final ArchRule type_name_constant = classes().that().resideInAPackage(DOMAIN)
            .should().beAnnotatedWith(Layers.ENTITY_ANNOTATION);

    // A member rule, with a parenthesized constant
    @ArchTest static final ArchRule member_literal = methods().that().areDeclaredInClassesThat().resideInAPackage("..util..")
            .should().beStatic();
    @ArchTest static final ArchRule member_constant = methods().that().areDeclaredInClassesThat().resideInAPackage(UTIL)
            .should().beStatic();

    // An exact code access
    @ArchTest static final ArchRule access_literal = noClasses().should().accessField(System.class, "out");
    @ArchTest static final ArchRule access_constant = noClasses().should().accessField(System.class, OUT);

    // A compile-time constant of the JDK: JarFile.MANIFEST_NAME = META_INF + "MANIFEST.MF"
    @ArchTest static final ArchRule library_literal = classes().that().resideInAPackage("..domain..")
            .should().haveSimpleNameNotEndingWith("META-INF/MANIFEST.MF");
    @ArchTest static final ArchRule library_constant = classes().that().resideInAPackage(DOMAIN)
            .should().haveSimpleNameNotEndingWith(java.util.jar.JarFile.MANIFEST_NAME);
}
