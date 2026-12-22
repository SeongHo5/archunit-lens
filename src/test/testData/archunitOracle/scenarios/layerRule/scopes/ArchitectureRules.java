import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.library.Architectures.layeredArchitecture;

// The four constraints of a layer rule, each with the three scopes of the dependencies it considers (#168). A dependency
// from com.example.wiring, or on a class of the JDK such as the superclass Object, counts only when all dependencies are
// considered, and one from or to com.example.shop.util, a package in no layer, does not count in layers only.
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule all_controllers_are_not_accessed = layeredArchitecture()
            .consideringAllDependencies()
            .layer("Controller").definedBy("..shop.controller..")
            .layer("Service").definedBy("..shop.service..")
            .layer("Persistence").definedBy("..shop.persistence..")
            .whereLayer("Controller").mayNotBeAccessedByAnyLayer();

    @ArchTest
    static final ArchRule all_only_services_access_persistence = layeredArchitecture()
            .consideringAllDependencies()
            .layer("Controller").definedBy("..shop.controller..")
            .layer("Service").definedBy("..shop.service..")
            .layer("Persistence").definedBy("..shop.persistence..")
            .whereLayer("Persistence").mayOnlyBeAccessedByLayers("Service");

    @ArchTest
    static final ArchRule all_persistence_accesses_no_layer = layeredArchitecture()
            .consideringAllDependencies()
            .layer("Controller").definedBy("..shop.controller..")
            .layer("Service").definedBy("..shop.service..")
            .layer("Persistence").definedBy("..shop.persistence..")
            .whereLayer("Persistence").mayNotAccessAnyLayer();

    @ArchTest
    static final ArchRule all_services_only_access_persistence = layeredArchitecture()
            .consideringAllDependencies()
            .layer("Controller").definedBy("..shop.controller..")
            .layer("Service").definedBy("..shop.service..")
            .layer("Persistence").definedBy("..shop.persistence..")
            .whereLayer("Service").mayOnlyAccessLayers("Persistence");

    @ArchTest
    static final ArchRule in_layers_controllers_are_not_accessed = layeredArchitecture()
            .consideringOnlyDependenciesInLayers()
            .layer("Controller").definedBy("..shop.controller..")
            .layer("Service").definedBy("..shop.service..")
            .layer("Persistence").definedBy("..shop.persistence..")
            .whereLayer("Controller").mayNotBeAccessedByAnyLayer();

    @ArchTest
    static final ArchRule in_layers_only_services_access_persistence = layeredArchitecture()
            .consideringOnlyDependenciesInLayers()
            .layer("Controller").definedBy("..shop.controller..")
            .layer("Service").definedBy("..shop.service..")
            .layer("Persistence").definedBy("..shop.persistence..")
            .whereLayer("Persistence").mayOnlyBeAccessedByLayers("Service");

    @ArchTest
    static final ArchRule in_layers_persistence_accesses_no_layer = layeredArchitecture()
            .consideringOnlyDependenciesInLayers()
            .layer("Controller").definedBy("..shop.controller..")
            .layer("Service").definedBy("..shop.service..")
            .layer("Persistence").definedBy("..shop.persistence..")
            .whereLayer("Persistence").mayNotAccessAnyLayer();

    @ArchTest
    static final ArchRule in_layers_services_only_access_persistence = layeredArchitecture()
            .consideringOnlyDependenciesInLayers()
            .layer("Controller").definedBy("..shop.controller..")
            .layer("Service").definedBy("..shop.service..")
            .layer("Persistence").definedBy("..shop.persistence..")
            .whereLayer("Service").mayOnlyAccessLayers("Persistence");

    @ArchTest
    static final ArchRule in_shop_controllers_are_not_accessed = layeredArchitecture()
            .consideringOnlyDependenciesInAnyPackage("com.example.shop..", "com.example.legacy..")
            .layer("Controller").definedBy("..shop.controller..")
            .layer("Service").definedBy("..shop.service..")
            .layer("Persistence").definedBy("..shop.persistence..")
            .whereLayer("Controller").mayNotBeAccessedByAnyLayer();

    @ArchTest
    static final ArchRule in_shop_only_services_access_persistence = layeredArchitecture()
            .consideringOnlyDependenciesInAnyPackage("com.example.shop..", "com.example.legacy..")
            .layer("Controller").definedBy("..shop.controller..")
            .layer("Service").definedBy("..shop.service..")
            .layer("Persistence").definedBy("..shop.persistence..")
            .whereLayer("Persistence").mayOnlyBeAccessedByLayers("Service");

    @ArchTest
    static final ArchRule in_shop_persistence_accesses_no_layer = layeredArchitecture()
            .consideringOnlyDependenciesInAnyPackage("com.example.shop..", "com.example.legacy..")
            .layer("Controller").definedBy("..shop.controller..")
            .layer("Service").definedBy("..shop.service..")
            .layer("Persistence").definedBy("..shop.persistence..")
            .whereLayer("Persistence").mayNotAccessAnyLayer();

    @ArchTest
    static final ArchRule in_shop_services_only_access_persistence = layeredArchitecture()
            .consideringOnlyDependenciesInAnyPackage("com.example.shop..", "com.example.legacy..")
            .layer("Controller").definedBy("..shop.controller..")
            .layer("Service").definedBy("..shop.service..")
            .layer("Persistence").definedBy("..shop.persistence..")
            .whereLayer("Service").mayOnlyAccessLayers("Persistence");
}
