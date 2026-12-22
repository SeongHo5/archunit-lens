import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.library.Architectures.layeredArchitecture;

// The type of a catch clause is a dependency from ArchUnit 1.5.0 on (#142), also for a layer rule (#168).
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule app_accesses_no_layer = layeredArchitecture()
            .consideringOnlyDependenciesInLayers()
            .layer("App").definedBy("..app..")
            .layer("Internal").definedBy("..internal..")
            .whereLayer("App").mayNotAccessAnyLayer();
}
