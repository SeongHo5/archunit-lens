package com.example;

import com.example.inherit.Api;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

@AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule supertypes_of_Child_are_interfaces = classes()
            .that().areAssignableFrom("com.example.inherit.Child")
            .should().beInterfaces();

    @ArchTest
    static final ArchRule supertypes_of_Extension_are_interfaces = classes()
            .that().areAssignableFrom("com.example.outside.Extension").and().resideInAPackage("..inherit..")
            .should().beInterfaces();

    @ArchTest
    static final ArchRule non_implementations_are_not_Api = classes()
            .that().doNotImplement(Api.class).and().resideInAPackage("..inherit..")
            .should().notBeAssignableTo(Api.class);

    @ArchTest
    static final ArchRule classes_implement_Api = classes()
            .that().areNotInterfaces().and().resideInAPackage("..inherit..")
            .should().implement(Api.class);

    @ArchTest
    static final ArchRule annotations_are_named_Marker = classes()
            .that().areAnnotations().and().resideInAPackage("..inherit..")
            .should().haveSimpleName("Marker");
}

@AnalyzeClasses(packages = "com.example.inherit")
class ScopedRules {
    @ArchTest
    static final ArchRule scoped_supertypes_of_Extension_are_interfaces = classes()
            .that().areAssignableFrom("com.example.outside.Extension")
            .should().beInterfaces();

    @ArchTest
    static final ArchRule scoped_supertypes_of_Child_are_interfaces = classes()
            .that().areAssignableFrom("com.example.inherit.Child")
            .should().beInterfaces();
}
