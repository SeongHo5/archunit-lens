import com.tngtech.archunit.core.domain.JavaModifier;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

// ArchUnit does not import an array type from a class file but stubs it: named by its descriptor, with the simple name
// of its element followed by [], the visibility of its element, abstract and final, and no supertype. Only interfaces
// are selected: a class depends on java.lang.Object through its implicit superclass (see dependencyRule/implicitObject).
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule app_interfaces_must_not_depend_on_arrays = noClasses().that().resideInAPackage("..app..")
            .and().areInterfaces()
            .should().dependOnClassesThat().haveSimpleNameEndingWith("[]");

    @ArchTest
    static final ArchRule app_interfaces_must_not_depend_on_plain_matrices = noClasses().that().resideInAPackage("..app..")
            .and().areInterfaces()
            .should().dependOnClassesThat().haveSimpleName("Plain[][]");

    // The simple name of an array of a nested class is cut after the last $ of its binary name.
    @ArchTest
    static final ArchRule app_interfaces_must_not_depend_on_nested_arrays = noClasses().that().resideInAPackage("..app..")
            .and().areInterfaces()
            .should().dependOnClassesThat().haveSimpleName("Nested[]");

    @ArchTest
    static final ArchRule app_interfaces_must_not_depend_on_adapter_arrays = noClasses().that().resideInAPackage("..app..")
            .and().areInterfaces()
            .should().dependOnClassesThat().haveFullyQualifiedName("[Lcom.example.infra.FooAdapter;");

    @ArchTest
    static final ArchRule app_interfaces_must_not_depend_on_int_matrices = noClasses().that().resideInAPackage("..app..")
            .and().areInterfaces()
            .should().dependOnClassesThat().haveNameMatching("\\[\\[I");

    // A stubbed array has no supertype, so it is not even assignable to Object.
    @ArchTest
    static final ArchRule app_interfaces_must_only_depend_on_objects = noClasses().that().resideInAPackage("..app..")
            .and().areInterfaces()
            .should().dependOnClassesThat().areNotAssignableTo(Object.class);

    @ArchTest
    static final ArchRule app_interfaces_must_not_depend_on_cloneables = noClasses().that().resideInAPackage("..app..")
            .and().areInterfaces()
            .should().dependOnClassesThat().implement(Cloneable.class);

    // The element classes are not final; their arrays are.
    @ArchTest
    static final ArchRule app_interfaces_must_not_depend_on_final_classes = noClasses().that().resideInAPackage("..app..")
            .and().areInterfaces()
            .should().dependOnClassesThat().haveModifier(JavaModifier.FINAL);

    // An array takes the visibility of its element, and a primitive array is public.
    @ArchTest
    static final ArchRule app_interfaces_must_only_depend_on_public_classes = noClasses().that().resideInAPackage("..app..")
            .and().areInterfaces()
            .should().dependOnClassesThat().doNotHaveModifier(JavaModifier.PUBLIC);
}
