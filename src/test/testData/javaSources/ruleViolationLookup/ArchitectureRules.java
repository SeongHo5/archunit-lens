package com.example.rules;

import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

@AnalyzeClasses(packages = "com.example.app")
public class ArchitectureRules {
    @ArchTest
    static final ArchRule services_end_with_service =
            classes().that().resideInAPackage("..service..").should().haveSimpleNameEndingWith("Service");

    @ArchTest
    static final ArchRule services_are_named_service =
            classes().that().resideInAPackage("..service..").should().haveSimpleNameEndingWith("Service");

    @ArchTest
    static final ArchRule domain_does_not_use_infra =
            noClasses().that().resideInAPackage("..domain..").should().dependOnClassesThat().resideInAPackage("..infra..");

    @ArchTest
    static final ArchRule api_types_are_interfaces =
            classes().that().resideInAPackage("..api..").should().beInterfaces();

    @ArchTest
    static final ArchRule api_methods_are_static =
            methods().that().areDeclaredInClassesThat().resideInAPackage("..api..").should().beStatic();

    @ArchTest
    static final ArchRule helper_is_not_evaluated =
            classes().should().notBeMetaAnnotatedWith(proxyAnnotations());
}
