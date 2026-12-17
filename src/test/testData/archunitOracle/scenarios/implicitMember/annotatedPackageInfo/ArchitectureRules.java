import com.tngtech.archunit.core.domain.JavaModifier;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule services_end_with_Service = classes()
            .that().resideInAPackage("..service..")
            .should().haveSimpleNameEndingWith("Service");

    @ArchTest
    static final ArchRule services_are_not_interfaces = classes()
            .that().resideInAnyPackage("..service..")
            .should().notBeInterfaces();

    @ArchTest
    static final ArchRule services_are_interfaces = classes()
            .that().resideInAnyPackage("..service..")
            .should().beInterfaces();

    @ArchTest
    static final ArchRule services_are_enums = classes()
            .that().resideInAnyPackage("..service..")
            .should().beEnums();

    @ArchTest
    static final ArchRule services_are_final = classes()
            .that().resideInAnyPackage("..service..")
            .should().haveModifier(JavaModifier.FINAL);

    @ArchTest
    static final ArchRule service_interfaces_end_with_Service = classes()
            .that().resideInAnyPackage("..service..").and().areInterfaces()
            .should().haveSimpleNameEndingWith("Service");
}
