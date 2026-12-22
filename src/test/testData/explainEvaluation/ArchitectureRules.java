package com.example.rules;

import com.example.app.Base;
import com.example.app.Service;
import com.example.legacy.Legacy;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.codeUnits;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noFields;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noMembers;

@AnalyzeClasses(packages = "com.example")
class ArchitectureRules {
    @ArchTest
    static final ArchRule services_end_with_Service = classes().that().areAnnotatedWith(Service.class)
            .should().haveSimpleNameEndingWith("Service");

    @ArchTest
    static final ArchRule entities_extend_Base = classes().that().haveSimpleNameEndingWith("Entity")
            .should().beAssignableTo(Base.class);

    @ArchTest
    static final ArchRule web_classes_are_public = classes().that().resideInAPackage("..web..")
            .should().bePublic();

    @ArchTest
    static final ArchRule order_must_not_call_legacy = noClasses().that().resideInAPackage("..order..")
            .should().callMethod(Legacy.class, "call");

    @ArchTest
    static final ArchRule order_must_not_depend_on_legacy = noClasses().that().resideInAPackage("..order..")
            .should().dependOnClassesThat().resideInAPackage("..legacy..");

    @ArchTest
    static final ArchRule order_must_only_access_order_and_java = classes().that().resideInAPackage("..order..")
            .should().onlyAccessClassesThat().resideInAnyPackage("..order..", "java..");

    @ArchTest
    static final ArchRule order_must_not_call_and_open_legacy = noClasses().that().resideInAPackage("..order..")
            .should().callMethod(Legacy.class, "call")
            .andShould().callMethod(Legacy.class, "open");

    @ArchTest
    static final ArchRule order_classes_are_not_services = noClasses().that().resideInAPackage("..order..")
            .should().beAnnotatedWith(Service.class);

    @ArchTest
    static final ArchRule order_fields_are_not_final = noFields().that().areDeclaredInClassesThat().resideInAPackage("..order..")
            .should().beFinal();

    @ArchTest
    static final ArchRule loader_code_units_are_public = codeUnits().that().areDeclaredInClassesThat().haveSimpleNameEndingWith("Loader")
            .should().bePublic();

    @ArchTest
    static final ArchRule no_loader_member_is_named_load = noMembers().that().areDeclaredInClassesThat().haveSimpleNameEndingWith("Loader")
            .should().haveName("load");

    @ArchTest
    static final ArchRule no_loader_is_package_private_and_top_level = noClasses().that().haveSimpleNameEndingWith("Loader")
            .should().bePackagePrivate().andShould().beTopLevelClasses();

    @ArchTest
    static final ArchRule loaders_are_interfaces_or_enums = classes().that().haveSimpleNameEndingWith("Loader")
            .should().beInterfaces().orShould().beEnums();

    @ArchTest
    static void method_rule(Object classes) {
    }
}
