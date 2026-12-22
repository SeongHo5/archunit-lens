package com.example.rules;

import com.example.annotations.Internal;
import com.example.util.Util;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.constructors;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noFields;

@AnalyzeClasses(packages = "")
public class MessageRules {
    @ArchTest
    static final ArchRule services_end_with_Service = classes().that().resideInAPackage("..service..")
            .should().haveSimpleNameEndingWith("Service").because("keep names uniform");

    @ArchTest
    static final ArchRule ports_are_interfaces = classes().that().resideInAPackage("..port..").should().beInterfaces();

    @ArchTest
    static final ArchRule factory_constructors_are_private = constructors().that()
            .areDeclaredInClassesThat().resideInAPackage("..factory..").should().bePrivate();

    @ArchTest
    static final ArchRule no_legacy_fields = noFields().should().haveNameMatching("legacy.*");

    @ArchTest
    static final ArchRule no_Util_counter = noClasses().should().accessField(Util.class, "counter");

    @ArchTest
    static final ArchRule no_Util_reset = noClasses().should().callMethod(Util.class, "reset");

    @ArchTest
    static final ArchRule no_new_Util = noClasses().should().callConstructor(Util.class);

    @ArchTest
    static final ArchRule domain_must_not_depend_on_infrastructure = noClasses().that().resideInAPackage("..domain..")
            .should().dependOnClassesThat().resideInAPackage("..infrastructure..");

    @ArchTest
    static final ArchRule api_is_not_Internal = classes().that().resideInAPackage("..api..")
            .should().notBeMetaAnnotatedWith(Internal.class);

    @ArchTest
    static final ArchRule markup_is_interfaces = classes().that().resideInAPackage("..markup..").should().beInterfaces()
            .because("use <b>ports</b> & adapters");

    @ArchTest
    static final ArchRule billing_classes_end_with_Service = classes().that().resideInAPackage("..billing..")
            .should().haveSimpleNameEndingWith("Service");

    @ArchTest
    static final ArchRule all_billing_types_end_with_Service = classes().that().resideInAPackage("com.example.billing..")
            .should().haveSimpleNameEndingWith("Service").because("ADR 7");

    @ArchTest
    static final ArchRule no_Util_find = noClasses().should().callMethod(Util.class, "find", int[].class);

    @ArchTest
    static final ArchRule gateways_are_interfaces = classes().that().resideInAPackage("..gateway..").should().beInterfaces()
            .as("gateways are ports").because("ADR 9");
}
