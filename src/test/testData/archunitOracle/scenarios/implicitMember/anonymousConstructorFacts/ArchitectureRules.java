import com.example.support.Base;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.constructors;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule anon_constructors_are_private = constructors()
            .that().areDeclaredInClassesThat().resideInAPackage("..anon..")
            .should().bePrivate();

    @ArchTest
    static final ArchRule anon_Static_constructors_are_private = constructors()
            .that().areDeclaredInClassesThat().haveSimpleNameEndingWith("Static")
            .should().bePrivate();

    @ArchTest
    static final ArchRule anon_not_Static_constructors_are_private = constructors()
            .that().areDeclaredInClassesThat().haveSimpleNameNotEndingWith("Static")
            .should().bePrivate();

    @ArchTest
    static final ArchRule runnable_constructors_are_private = constructors()
            .that().areDeclaredInClassesThat().implement(Runnable.class)
            .should().bePrivate();

    @ArchTest
    static final ArchRule base_constructors_are_private = constructors()
            .that().areDeclaredInClassesThat().areAssignableTo(Base.class)
            .should().bePrivate();

    @ArchTest
    static final ArchRule enum_constructors_are_private = constructors()
            .that().areDeclaredInClassesThat().areEnums()
            .should().bePrivate();

    @ArchTest
    static final ArchRule non_enum_constructors_are_private = constructors()
            .that().areDeclaredInClassesThat().areNotEnums()
            .should().bePrivate();
}
