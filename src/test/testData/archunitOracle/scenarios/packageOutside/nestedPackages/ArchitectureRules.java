import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule only_internal_classes_are_helpers = classes()
            .that().resideOutsideOfPackage("..internal..").and().resideInAPackage("com.example.outside..")
            .should().haveSimpleNameNotEndingWith("Helper");

    @ArchTest
    static final ArchRule classes_outside_app_and_lib_are_helpers = classes()
            .that().resideOutsideOfPackages("..app..", "..lib..").and().resideInAPackage("com.example.outside..")
            .should().haveSimpleNameEndingWith("Helper");

    @ArchTest
    static final ArchRule helpers_reside_outside_internal = classes()
            .that().haveSimpleNameEndingWith("Helper")
            .should().resideOutsideOfPackage("..internal..");

    @ArchTest
    static final ArchRule lib_classes_reside_outside_lib_and_misc = classes()
            .that().resideInAPackage("..lib..")
            .should().resideOutsideOfPackages("com.example.outside.lib", "..misc..");

    @ArchTest
    static final ArchRule outside_classes_reside_deeper = classes()
            .that().resideInAPackage("com.example.outside..")
            .should().resideOutsideOfPackage("com.example.outside.(*)");

    @ArchTest
    static final ArchRule classes_outside_any_direct_subpackage_are_internal = classes()
            .that().resideOutsideOfPackage("com.example.outside.(*)").and().resideInAPackage("com.example.outside..")
            .should().resideInAPackage("..internal..");
}
