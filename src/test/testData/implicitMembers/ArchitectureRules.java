package com.example;

import com.example.service.Marker;
import com.tngtech.archunit.core.domain.JavaModifier;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.constructors;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noFields;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noMethods;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest static final ArchRule constructors_are_private = constructors()
            .that().areDeclaredInClassesThat().resideInAPackage("..mem..")
            .should().bePrivate();
    @ArchTest static final ArchRule methods_are_not_public = noMethods()
            .that().areDeclaredInClassesThat().resideInAPackage("..mem..")
            .should().bePublic();
    @ArchTest static final ArchRule methods_are_not_static = noMethods()
            .that().areDeclaredInClassesThat().resideInAPackage("..mem..")
            .should().beStatic();
    @ArchTest static final ArchRule fields_are_not_final = noFields()
            .that().areDeclaredInClassesThat().resideInAPackage("..mem..")
            .should().beFinal();
    @ArchTest static final ArchRule methods_are_not_final = noMethods()
            .that().areDeclaredInClassesThat().resideInAPackage("..mem..")
            .should().beFinal();

    @ArchTest static final ArchRule services_end_with_Service = classes()
            .that().resideInAPackage("..service..")
            .should().haveSimpleNameEndingWith("Service");
    @ArchTest static final ArchRule services_are_marked = classes()
            .that().resideInAnyPackage("..service..")
            .should().beAnnotatedWith(Marker.class);
    @ArchTest static final ArchRule annotated_must_not_be_Marker = noClasses()
            .that().resideInAPackage("..annotated..")
            .should().beAnnotatedWith(Marker.class);
    @ArchTest static final ArchRule annotated_must_not_be_FunctionalInterface = noClasses()
            .that().resideInAPackage("..annotated..")
            .should().beAnnotatedWith(FunctionalInterface.class);
    @ArchTest static final ArchRule marked_must_not_be_deprecated = classes()
            .that().areAnnotatedWith(Marker.class)
            .should().notBeAnnotatedWith(Deprecated.class);
    @ArchTest static final ArchRule interfaces_must_not_be_marked = classes()
            .that().areInterfaces()
            .should().notBeMetaAnnotatedWith(Marker.class);
    @ArchTest static final ArchRule annotated_classes_are_not_Marker = classes()
            .that().resideInAPackage("..annotated..").and().doNotHaveSimpleName("package-info")
            .should().notBeAnnotatedWith(Marker.class);
    @ArchTest static final ArchRule annotated_no_classes_are_Marker = noClasses()
            .that().resideInAPackage("..annotated..").and().doNotHaveSimpleName("package-info")
            .should().beAnnotatedWith(Marker.class);
    @ArchTest static final ArchRule plain_end_with_Service = classes()
            .that().resideInAPackage("..plain..")
            .should().haveSimpleNameEndingWith("Service");

    @ArchTest static final ArchRule anon_are_not_enums = classes()
            .that().resideInAPackage("..anon..")
            .should().notBeEnums();
    @ArchTest static final ArchRule anon_are_final = classes()
            .that().resideInAPackage("..anon..")
            .should().haveModifier(JavaModifier.FINAL);
    @ArchTest static final ArchRule anon_are_not_final = classes()
            .that().resideInAPackage("..anon..")
            .should().notHaveModifier(JavaModifier.FINAL);
    @ArchTest static final ArchRule anon_non_enums_end_with_Holder = classes()
            .that().resideInAPackage("..anon..").and().areNotEnums()
            .should().haveSimpleNameEndingWith("Holder");
    @ArchTest static final ArchRule anon_enums_end_with_Mode = classes()
            .that().areEnums().and().resideInAPackage("..anon..")
            .should().haveSimpleNameEndingWith("Mode");

    @ArchTest static final ArchRule ctor_constructors_are_private = constructors()
            .that().areDeclaredInClassesThat().resideInAPackage("..ctor..")
            .should().bePrivate();
    @ArchTest static final ArchRule step_constructors_are_private = constructors()
            .that().areDeclaredInClassesThat().haveSimpleNameEndingWith("Step")
            .should().bePrivate();

    @ArchTest static final ArchRule pkg_not_interfaces = classes()
            .that().resideInAnyPackage("..pkg..")
            .should().notBeInterfaces();
    @ArchTest static final ArchRule pkg_interfaces = classes()
            .that().resideInAnyPackage("..pkg..")
            .should().beInterfaces();
    @ArchTest static final ArchRule pkg_enums = classes()
            .that().resideInAnyPackage("..pkg..")
            .should().beEnums();
    @ArchTest static final ArchRule pkg_not_enums = classes()
            .that().resideInAnyPackage("..pkg..")
            .should().notBeEnums();
    @ArchTest static final ArchRule pkg_final = classes()
            .that().resideInAnyPackage("..pkg..")
            .should().haveModifier(JavaModifier.FINAL);
    @ArchTest static final ArchRule pkg_interfaces_end_with_Service = classes()
            .that().resideInAnyPackage("..pkg..").and().areInterfaces()
            .should().haveSimpleNameEndingWith("Service");
}
