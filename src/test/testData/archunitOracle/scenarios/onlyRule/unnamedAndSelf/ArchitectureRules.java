import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

// Dependencies on local and anonymous classes, and references of a class to itself: no dependency, but an access.
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule app_must_only_depend_on_java = classes().that().resideInAPackage("..app..")
            .should().onlyDependOnClassesThat().resideInAPackage("java..");

    @ArchTest
    static final ArchRule app_must_only_access_java = classes().that().resideInAPackage("..app..")
            .should().onlyAccessClassesThat().resideInAPackage("java..");

    @ArchTest
    static final ArchRule app_must_only_depend_on_app_and_java = classes().that().resideInAPackage("..app..")
            .should().onlyDependOnClassesThat().resideInAnyPackage("..app..", "java..");

    @ArchTest
    static final ArchRule app_must_only_access_app_and_java = classes().that().resideInAPackage("..app..")
            .should().onlyAccessClassesThat().resideInAnyPackage("..app..", "java..");
}
