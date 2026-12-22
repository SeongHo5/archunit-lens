import com.example.app.api.Exported;
import com.example.app.internal.Secret;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.library.Architectures.layeredArchitecture;

// How a layer rule is put together (#168): overlapping, redefined, and optional layers, several constraints of one layer,
// constants, ignored dependencies, and the calls that change the rule description.
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    private static final String API = "Api";
    private static final String APP = "com.example.app";

    @ArchTest
    static final ArchRule constants_name_layers_and_packages = layeredArchitecture()
            .consideringOnlyDependenciesInLayers()
            .layer(API).definedBy(APP + ".api..")
            .layer("Internal").definedBy(APP + ".internal..")
            .whereLayer("Internal").mayNotBeAccessedByAnyLayer()
            .because("internals are " + "hidden");

    @ArchTest
    static final ArchRule a_class_can_be_in_two_layers = layeredArchitecture()
            .consideringOnlyDependenciesInLayers()
            .layer("App").definedBy("com.example.app..")
            .layer("Api").definedBy("..api..")
            .layer("Internal").definedBy("..internal..")
            .whereLayer("Internal").mayOnlyBeAccessedByLayers("Api");

    @ArchTest
    static final ArchRule every_constraint_of_a_layer_applies = layeredArchitecture()
            .consideringOnlyDependenciesInLayers()
            .layer("Api").definedBy("..api..")
            .layer("Jobs").definedBy("..jobs..", "..batch..")
            .layer("Internal").definedBy("..internal..")
            .whereLayer("Internal").mayOnlyBeAccessedByLayers("Api", "Jobs")
            .whereLayer("Internal").mayOnlyBeAccessedByLayers("Jobs", "Jobs")
            .whereLayer("Internal").mayNotAccessAnyLayer();

    @ArchTest
    static final ArchRule the_last_definition_of_a_layer_counts = layeredArchitecture()
            .consideringOnlyDependenciesInLayers()
            .layer("Internal").definedBy("..api..")
            .layer("Client").definedBy("..api..", "..jobs..")
            .whereLayer("Internal").mayNotBeAccessedByAnyLayer()
            .layer("Internal").definedBy("..internal..");

    @ArchTest
    static final ArchRule ignored_by_class = layeredArchitecture()
            .consideringOnlyDependenciesInLayers()
            .layer("Api").definedBy("..api..")
            .layer("Jobs").definedBy("..jobs..")
            .layer("Internal").definedBy("..internal..")
            .whereLayer("Internal").mayNotBeAccessedByAnyLayer()
            .ignoreDependency(Exported.Nested.class, Secret.class);

    @ArchTest
    static final ArchRule ignored_by_name = layeredArchitecture()
            .consideringOnlyDependenciesInLayers()
            .layer("Api").definedBy("..api..")
            .layer("Jobs").definedBy("..jobs..")
            .layer("Internal").definedBy("..internal..")
            .whereLayer("Internal").mayNotBeAccessedByAnyLayer()
            .ignoreDependency("com.example.app.jobs.Job", "com.example.app.internal.Secret")
            .ignoreDependency("com.example.app.api.Exported.Nested", "com.example.app.internal.Secret");

    @ArchTest
    static final ArchRule optional_layer = layeredArchitecture()
            .consideringOnlyDependenciesInLayers()
            .layer("Internal").definedBy("..internal..")
            .optionalLayer("Jobs").definedBy("..jobs..")
            .whereLayer("Internal").mayNotBeAccessedByAnyLayer();

    @ArchTest
    static final ArchRule optional_layers = layeredArchitecture()
            .consideringOnlyDependenciesInLayers()
            .layer("Jobs").definedBy("..jobs..")
            .layer("Internal").definedBy("..internal..")
            .whereLayer("Jobs").mayNotAccessAnyLayer()
            .withOptionalLayers(true);

    @ArchTest
    static final ArchRule an_empty_should_is_allowed_before_the_reason = layeredArchitecture()
            .consideringOnlyDependenciesInLayers()
            .layer("Jobs").definedBy("..jobs..")
            .layer("Internal").definedBy("..internal..")
            .whereLayer("Jobs").mayNotAccessAnyLayer()
            .allowEmptyShould(true)
            .because("jobs are independent")
            .allowEmptyShould(false);

    @ArchTest
    static final ArchRule an_empty_should_is_allowed_after_the_reason = layeredArchitecture()
            .consideringOnlyDependenciesInLayers()
            .layer("Jobs").definedBy("..jobs..")
            .layer("Internal").definedBy("..internal..")
            .whereLayer("Jobs").mayNotAccessAnyLayer()
            .because("jobs are independent")
            .allowEmptyShould(true)
            .because("they run alone");

    @ArchTest
    static final ArchRule described = layeredArchitecture()
            .consideringOnlyDependenciesInLayers()
            .layer("Jobs").definedBy("..jobs..")
            .layer("Internal").definedBy("..internal..")
            .whereLayer("Jobs").mayNotAccessAnyLayer()
            .as("Jobs are independent")
            .because("they run alone");
}
