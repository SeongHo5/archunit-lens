import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.library.Architectures.layeredArchitecture;

// The classes that a dependency of a layer can point to (#168): arrays, classes of the JDK, which are no imported classes
// and so are never checked for who accesses them, and classes that javac numbers.
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule app_accesses_no_layer = layeredArchitecture()
            .consideringAllDependencies()
            .layer("App").definedBy("..app..")
            .layer("Internal").definedBy("..internal..")
            .whereLayer("App").mayNotAccessAnyLayer();

    @ArchTest
    static final ArchRule app_accesses_no_layer_in_layers = layeredArchitecture()
            .consideringOnlyDependenciesInLayers()
            .layer("App").definedBy("..app..")
            .layer("Internal").definedBy("..internal..")
            .whereLayer("App").mayNotAccessAnyLayer();

    @ArchTest
    static final ArchRule internal_is_not_accessed = layeredArchitecture()
            .consideringAllDependencies()
            .layer("App").definedBy("..app..")
            .layer("Internal").definedBy("..internal..")
            .whereLayer("Internal").mayNotBeAccessedByAnyLayer();

    @ArchTest
    static final ArchRule internal_and_app_are_kept_apart = layeredArchitecture()
            .consideringOnlyDependenciesInLayers()
            .layer("App").definedBy("..app..")
            .layer("Internal").definedBy("..internal..")
            .whereLayer("App").mayNotAccessAnyLayer()
            .whereLayer("Internal").mayNotBeAccessedByAnyLayer();

    @ArchTest
    static final ArchRule jdk_is_not_accessed = layeredArchitecture()
            .consideringAllDependencies()
            .layer("App").definedBy("..app..")
            .layer("Internal").definedBy("..internal..")
            .layer("Jdk").definedBy("java..")
            .whereLayer("Jdk").mayNotBeAccessedByAnyLayer()
            .withOptionalLayers(true);

    @ArchTest
    static final ArchRule jdk_is_allowed = layeredArchitecture()
            .consideringAllDependencies()
            .layer("App").definedBy("..app..")
            .layer("Internal").definedBy("..internal..")
            .layer("Jdk").definedBy("java..")
            .whereLayer("App").mayOnlyAccessLayers("Jdk")
            .withOptionalLayers(true);

    @ArchTest
    static final ArchRule ignored_element_of_an_array = layeredArchitecture()
            .consideringOnlyDependenciesInLayers()
            .layer("App").definedBy("..app..")
            .layer("Internal").definedBy("..internal..")
            .whereLayer("App").mayNotAccessAnyLayer()
            .ignoreDependency("com.example.app.HoldsArray", "com.example.internal.Secret");

    @ArchTest
    static final ArchRule ignored_array = layeredArchitecture()
            .consideringOnlyDependenciesInLayers()
            .layer("App").definedBy("..app..")
            .layer("Internal").definedBy("..internal..")
            .whereLayer("App").mayNotAccessAnyLayer()
            .ignoreDependency("com.example.app.HoldsArray", "com.example.internal.Secret")
            .ignoreDependency("com.example.app.HoldsArray", "[Lcom.example.internal.Secret;");

    @ArchTest
    static final ArchRule ignored_anonymous_class = layeredArchitecture()
            .consideringOnlyDependenciesInLayers()
            .layer("App").definedBy("..app..")
            .layer("Internal").definedBy("..internal..")
            .whereLayer("App").mayNotAccessAnyLayer()
            .ignoreDependency("com.example.app.CreatesAnonymous$1", "com.example.internal.Secret");

    @ArchTest
    static final ArchRule ignored_package_info = layeredArchitecture()
            .consideringOnlyDependenciesInLayers()
            .layer("App").definedBy("..app..")
            .layer("Internal").definedBy("..internal..")
            .whereLayer("App").mayNotAccessAnyLayer()
            .ignoreDependency("com.example.app.package-info", "com.example.internal.Marker");

    @ArchTest
    static final ArchRule ignored_switch = layeredArchitecture()
            .consideringOnlyDependenciesInLayers()
            .layer("App").definedBy("..app..")
            .layer("Internal").definedBy("..internal..")
            .whereLayer("App").mayNotAccessAnyLayer()
            .ignoreDependency("com.example.app.SwitchesOnStatus", "com.example.internal.Status");

    @ArchTest
    static final ArchRule ignored_switch_with_its_generated_class = layeredArchitecture()
            .consideringOnlyDependenciesInLayers()
            .layer("App").definedBy("..app..")
            .layer("Internal").definedBy("..internal..")
            .whereLayer("App").mayNotAccessAnyLayer()
            .ignoreDependency("com.example.app.SwitchesOnStatus", "com.example.internal.Status")
            .ignoreDependency("com.example.app.SwitchesOnStatus$1", "com.example.internal.Status");

    @ArchTest
    static final ArchRule ignored_switch_with_another_number = layeredArchitecture()
            .consideringOnlyDependenciesInLayers()
            .layer("App").definedBy("..app..")
            .layer("Internal").definedBy("..internal..")
            .whereLayer("App").mayNotAccessAnyLayer()
            .ignoreDependency("com.example.app.SwitchesOnStatus", "com.example.internal.Status")
            .ignoreDependency("com.example.app.SwitchesOnStatus$2", "com.example.internal.Status");
}
