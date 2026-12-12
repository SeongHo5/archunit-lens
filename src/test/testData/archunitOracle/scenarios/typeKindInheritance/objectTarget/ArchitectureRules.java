import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule interfaces_are_not_assignable_to_Object = classes()
            .that().areInterfaces().and().resideInAPackage("..objects..")
            .should().notBeAssignableTo(Object.class);

    @ArchTest
    static final ArchRule interfaces_are_assignable_to_Object = classes()
            .that().areInterfaces().and().resideInAPackage("..objects..")
            .should().beAssignableTo(Object.class);

    @ArchTest
    static final ArchRule Object_subtypes_are_not_interfaces = classes()
            .that().areAssignableTo(Object.class).and().resideInAPackage("..objects..")
            .should().notBeInterfaces();

    @ArchTest
    static final ArchRule non_Object_subtypes_are_interfaces = classes()
            .that().areNotAssignableTo("java.lang.Object").and().resideInAPackage("..objects..")
            .should().beInterfaces();

    @ArchTest
    static final ArchRule classes_are_assignable_to_Object = classes()
            .that().resideInAPackage("..objects..")
            .should().beAssignableTo("java.lang.Object");
}
