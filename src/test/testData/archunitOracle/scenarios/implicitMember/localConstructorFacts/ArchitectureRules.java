import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.constructors;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule local_constructors_are_private = constructors()
            .that().areDeclaredInClassesThat().resideInAPackage("..local..")
            .should().bePrivate();

    @ArchTest
    static final ArchRule Step_constructors_are_private = constructors()
            .that().areDeclaredInClassesThat().haveSimpleNameEndingWith("Step")
            .should().bePrivate();

    @ArchTest
    static final ArchRule non_Step_constructors_are_private = constructors()
            .that().areDeclaredInClassesThat().haveSimpleNameNotEndingWith("Step")
            .should().bePrivate();

    @ArchTest
    static final ArchRule local_enum_constructors_are_private = constructors()
            .that().areDeclaredInClassesThat().areEnums()
            .should().bePrivate();

    @ArchTest
    static final ArchRule local_non_interface_constructors_are_private = constructors()
            .that().areDeclaredInClassesThat().areNotInterfaces()
            .should().bePrivate();
}
