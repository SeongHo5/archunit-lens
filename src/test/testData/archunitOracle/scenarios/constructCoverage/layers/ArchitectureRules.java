import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.library.Architectures.layeredArchitecture;
import static com.tngtech.archunit.library.Architectures.onionArchitecture;

// Each construct once with a dependency on a class of the other layer, and once without one, checked from both ends (#168).
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule app_must_not_access_infra = layeredArchitecture()
            .consideringOnlyDependenciesInLayers()
            .layer("App").definedBy("..app..")
            .layer("Infra").definedBy("..infra..")
            .whereLayer("App").mayNotAccessAnyLayer();

    @ArchTest
    static final ArchRule infra_must_not_be_accessed = layeredArchitecture()
            .consideringAllDependencies()
            .layer("App").definedBy("..app..")
            .layer("Infra").definedBy("..infra..")
            .whereLayer("Infra").mayNotBeAccessedByAnyLayer();

    @ArchTest
    static final ArchRule app_must_not_access_an_adapter = onionArchitecture()
            .applicationServices("..app..")
            .adapter("infra", "..infra..")
            .withOptionalLayers(true);
}
