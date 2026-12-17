import com.example.shared.Layers;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/** Issue #156: arguments that are compile-time constants of this class, of another class, and of the JDK. */
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    private static final String BASE = "com.example";
    private static final String SERVICE = "..service..";

    @ArchTest
    static final ArchRule services_end_with_the_service_suffix = classes()
            .that().resideInAPackage(SERVICE)
            .should().haveSimpleNameEndingWith(Layers.SERVICE_SUFFIX);

    @ArchTest
    static final ArchRule domain_does_not_depend_on_web = noClasses()
            .that().resideInAPackage(BASE + ".domain..")
            .should().dependOnClassesThat().resideInAPackage(Layers.BASE + ".web..");

    @ArchTest
    static final ArchRule services_contain_the_manifest_name = classes()
            .that().resideInAPackage(SERVICE)
            .should().haveSimpleNameContaining(java.util.jar.JarFile.MANIFEST_NAME);
}
