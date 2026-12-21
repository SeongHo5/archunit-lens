import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.Priority;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.priority;

// An access is a field access, a method or constructor call, or a method or constructor reference, to the class that
// javac records as the owner of the member. A type that a class only names, such as the type of a field, a signature
// type, a supertype, an annotation, an instanceof check, a class literal, or a cast, is a dependency but no access.
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule app_must_not_access_infra = noClasses().that().resideInAPackage("..app..")
            .should().accessClassesThat().resideInAPackage("..infra..");

    // The target leaf is decided on the owner of each access, so the constructor of InfraBase is not one of Infra.
    @ArchTest
    static final ArchRule app_must_not_access_Infra = noClasses().that().resideInAPackage("..app..")
            .should().accessClassesThat().haveSimpleName("Infra");

    @ArchTest
    static final ArchRule app_must_not_access_InfraBase = priority(Priority.HIGH).noClasses().that().resideInAPackage("..app..")
            .should().accessClassesThat().haveSimpleName("InfraBase");

    // The classes that only name a type of infra depend on it.
    @ArchTest
    static final ArchRule app_must_not_depend_on_infra = noClasses().that().resideInAPackage("..app..")
            .should().dependOnClassesThat().resideInAPackage("..infra..");
}
