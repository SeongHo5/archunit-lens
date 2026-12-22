import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.library.Architectures.layeredArchitecture;

// A layer that may access no layer, in a rule that considers every dependency (#168): ArchUnit reads a dependency of every
// class but an interface on its implicit superclass, and javac adds calls to classes of the JDK.
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule app_accesses_no_layer = layeredArchitecture()
            .consideringAllDependencies()
            .layer("App").definedBy("..app..")
            .whereLayer("App").mayNotAccessAnyLayer();

    @ArchTest
    static final ArchRule app_accesses_the_jdk_only = layeredArchitecture()
            .consideringAllDependencies()
            .layer("App").definedBy("..app..")
            .layer("Jdk").definedBy("java..")
            .whereLayer("App").mayOnlyAccessLayers("Jdk")
            .withOptionalLayers(true);
}
