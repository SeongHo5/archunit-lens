package com.example.rules;

import com.tngtech.archunit.Internal;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import java.lang.annotation.Documented;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noFields;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noMethods;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest static final ArchRule require_suppress_warnings = classes().that().resideInAPackage("com.example.source")
            .should().beAnnotatedWith("java.lang.SuppressWarnings");
    @ArchTest static final ArchRule require_deprecated = classes().that().resideInAPackage("com.example.source")
            .should().beAnnotatedWith(Deprecated.class);
    @ArchTest static final ArchRule require_documented_meta = classes().that().resideInAPackage("com.example.source")
            .should().beMetaAnnotatedWith(Documented.class);
    @ArchTest static final ArchRule require_internal_meta = classes().that().resideInAPackage("com.example.source")
            .should().beMetaAnnotatedWith(Internal.class);

    @ArchTest static final ArchRule no_deprecated_fields = noFields().that().areDeclaredInClassesThat()
            .resideInAPackage("com.example.members").should().beAnnotatedWith(Deprecated.class);
    @ArchTest static final ArchRule no_suppressed_fields = noFields().that().areDeclaredInClassesThat()
            .resideInAPackage("com.example.members").should().beAnnotatedWith("java.lang.SuppressWarnings");
    @ArchTest static final ArchRule no_safe_varargs_methods = noMethods().that().areDeclaredInClassesThat()
            .resideInAPackage("com.example.members").should().beAnnotatedWith(SafeVarargs.class);
    @ArchTest static final ArchRule no_suppressed_methods = noMethods().that().areDeclaredInClassesThat()
            .resideInAPackage("com.example.members").should().beAnnotatedWith("java.lang.SuppressWarnings");
}
