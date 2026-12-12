package com.example.architecture;

import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    private static final String ADR_LINK = "see ADR-7";

    @ArchTest
    static final ArchRule service_suffix = classes().that().resideInAPackage("..service..")
            .should().haveSimpleNameEndingWith("Service")
            .because("Service layer naming convention, " + ADR_LINK)
            .allowEmptyShould(true);

    @ArchTest
    static final ArchRule service_types = classes().that().resideInAPackage("..service..")
            .should().notBeInterfaces()
            .as("Service types are classes")
            .because(ADR_LINK);

    @ArchTest
    static final ArchRule service_methods = methods().that()
            .areDeclaredInClassesThat().resideInAPackage("..service..")
            .should().beStatic()
            .allowEmptyShould(false)
            .as("Service methods are static")
            .because(reasonHelper());

    @ArchTest
    static final ArchRule no_system_out = noClasses()
            .should().accessField(java.lang.System.class, "out")
            .as("No console output")
            .because("Use the logger.");

    @ArchTest
    static final ArchRule service_dependencies = noClasses().that().resideInAPackage("..service..")
            .should().dependOnClassesThat().resideInAPackage("..infrastructure..")
            .allowEmptyShould(true)
            .as("Services use ports")
            .because("Adapters live outside services.");

    @ArchTest
    static final ArchRule modifier_followed_by_condition = classes().that().resideInAPackage("..service..")
            .should().notBeInterfaces()
            .because("Service layer naming convention")
            .andShould().haveSimpleNameEndingWith("Service");

    private static String reasonHelper() {
        return "Computed at test runtime.";
    }
}
