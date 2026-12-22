package com.example;

import com.example.polarity.Internal;
import com.tngtech.archunit.core.domain.JavaModifier;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

@AnalyzeClasses(packages = "com.example.polarity")
class ArchitectureRules {
    @ArchTest
    static final ArchRule published_classes_are_not_internal = noClasses()
            .that().areAnnotatedWith("com.example.polarity.Published").should().beAnnotatedWith("com.example.polarity.Internal");

    @ArchTest
    static final ArchRule services_are_interfaces_or_enums = classes()
            .that().resideInAPackage("..svc..").should().beInterfaces().orShould().beEnums();

    @ArchTest
    static final ArchRule no_api_class_is_an_Impl = noClasses()
            .that().resideInAPackage("..api..").should().haveSimpleNameEndingWith("Impl");

    @ArchTest
    static final ArchRule every_api_name_ends_with_Api = noClasses()
            .that().resideInAPackage("..api..").should().haveSimpleNameNotEndingWith("Api");

    @ArchTest
    static final ArchRule no_joined_class_is_public_or_final = noClasses()
            .that().resideInAPackage("..joined..").should().bePublic().orShould().haveModifier(JavaModifier.FINAL);

    @ArchTest
    static final ArchRule no_joined_class_is_public_and_final = noClasses()
            .that().resideInAPackage("..joined..").should().bePublic().andShould().haveModifier(JavaModifier.FINAL);

    @ArchTest
    static final ArchRule joined_classes_are_interfaces_or_final_and_marked = classes()
            .that().resideInAPackage("..joined..")
            .should().beInterfaces().orShould().haveModifier(JavaModifier.FINAL).andShould().beAnnotatedWith(Internal.class);

    @ArchTest
    static final ArchRule undecided_classes_are_internal_or_interfaces = classes()
            .that().resideInAPackage("..undecided..").should().beAnnotatedWith(Internal.class).orShould().beInterfaces();

    @ArchTest
    static final ArchRule no_undecided_class_is_internal_or_an_enum = noClasses()
            .that().resideInAPackage("..undecided..").should().beAnnotatedWith(Internal.class).orShould().beEnums();

    @ArchTest
    static final ArchRule no_undecided_class_is_internal_and_an_enum = noClasses()
            .that().resideInAPackage("..undecided..").should().beAnnotatedWith(Internal.class).andShould().beEnums();

    @ArchTest
    static final ArchRule no_removed_class_is_nested = noClasses()
            .that().resideInAPackage("..removed..").should().beNestedClasses();

    @ArchTest
    static final ArchRule removed_classes_are_top_level_or_internal = classes()
            .that().resideInAPackage("..removed..").should().beTopLevelClasses().orShould().beAnnotatedWith(Internal.class);

    @ArchTest
    static final ArchRule removed_classes_have_top_level_names = classes()
            .that().resideInAPackage("..removed..").should().haveNameMatching("com\\.example\\.polarity\\.removed\\.\\w+");
}
