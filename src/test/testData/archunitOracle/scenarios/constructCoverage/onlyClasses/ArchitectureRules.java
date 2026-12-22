import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

// Each construct once with an access to a class that the rules do not allow, and once with allowed classes only. The
// package-info class of the annotated package has a dependency on the annotation type, but no access.
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule app_must_only_depend_on_app_and_java = classes().that().resideInAPackage("..app..")
            .should().onlyDependOnClassesThat().resideInAnyPackage("..app..", "java..");

    @ArchTest
    static final ArchRule app_must_only_access_app_and_java = classes().that().resideInAPackage("..app..")
            .should().onlyAccessClassesThat().resideInAnyPackage("..app..", "java..");
}
