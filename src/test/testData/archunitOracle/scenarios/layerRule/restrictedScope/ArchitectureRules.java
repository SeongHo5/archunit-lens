import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.library.Architectures.layeredArchitecture;

// A test that does not import every package (#168). ArchUnit reads the declarations of a class that an imported class
// refers to from the class path, and so finds who accesses a layer among those classes too. It checks only imported classes
// for what a layer accesses.
@com.tngtech.archunit.junit.AnalyzeClasses(packages = {"com.example.data", "com.example.service", "com.example.web"})
class ArchitectureRules {
    @ArchTest
    static final ArchRule data_is_accessed_by_service_only = layeredArchitecture()
            .consideringAllDependencies()
            .layer("Service").definedBy("..service..")
            .layer("Data").definedBy("..data..")
            .whereLayer("Data").mayOnlyBeAccessedByLayers("Service");

    @ArchTest
    static final ArchRule data_is_not_accessed_by_a_layer = layeredArchitecture()
            .consideringOnlyDependenciesInLayers()
            .layer("Web").definedBy("..web..")
            .layer("Listener").definedBy("..listener..")
            .layer("Data").definedBy("..data..")
            .whereLayer("Data").mayNotBeAccessedByAnyLayer()
            .withOptionalLayers(true);

    @ArchTest
    static final ArchRule web_and_util_access_no_layer = layeredArchitecture()
            .consideringOnlyDependenciesInLayers()
            .layer("Web").definedBy("..web..")
            .layer("Util").definedBy("..util..", "..listener..")
            .layer("Data").definedBy("..data..")
            .whereLayer("Web").mayNotAccessAnyLayer()
            .whereLayer("Util").mayNotAccessAnyLayer()
            .withOptionalLayers(true);
}
