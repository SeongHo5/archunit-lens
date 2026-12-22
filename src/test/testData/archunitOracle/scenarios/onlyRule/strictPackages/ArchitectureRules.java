import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

// Rules that do not allow the JDK. ArchUnit reads a dependency of every class on its implicit superclass, so such a
// dependency rule is violated by every class but an interface; the implicit super() makes an access rule fail likewise.
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule app_must_only_depend_on_app = classes().that().resideInAPackage("..app..")
            .should().onlyDependOnClassesThat().resideInAPackage("..app..");

    @ArchTest
    static final ArchRule app_must_only_access_app = classes().that().resideInAPackage("..app..")
            .should().onlyAccessClassesThat().resideInAPackage("..app..");

    // Interfaces have no implicit super(), so the calls that javac writes for the code of their methods decide alone.
    @ArchTest
    static final ArchRule interfaces_must_only_access_app = classes().that().areInterfaces()
            .should().onlyAccessClassesThat().resideInAPackage("..app..");
}
