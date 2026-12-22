import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.library.Architectures.layeredArchitecture;

// Which layers ArchUnit reports as empty (#168): each one without a class, unless optionalLayer(...) or the last call of
// withOptionalLayers(...) or allowEmptyShould(...) makes it optional. The constraint on App is the control that the rules
// are evaluated.
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule every_empty_layer_is_reported = layeredArchitecture()
            .consideringOnlyDependenciesInLayers()
            .layer("App").definedBy("..app..")
            .layer("Lib").definedBy("..lib..")
            .layer("Web").definedBy("..web..")
            .layer("Data access").definedBy("..data..", "..jpa..")
            .whereLayer("App").mayNotAccessAnyLayer();

    @ArchTest
    static final ArchRule an_optional_layer_may_be_empty = layeredArchitecture()
            .consideringOnlyDependenciesInLayers()
            .layer("App").definedBy("..app..")
            .layer("Lib").definedBy("..lib..")
            .optionalLayer("Web").definedBy("..web..")
            .layer("Data").definedBy("..data..")
            .whereLayer("App").mayNotAccessAnyLayer();

    @ArchTest
    static final ArchRule optional_layers_may_be_empty = layeredArchitecture()
            .consideringOnlyDependenciesInLayers()
            .layer("App").definedBy("..app..")
            .layer("Lib").definedBy("..lib..")
            .layer("Web").definedBy("..web..")
            .whereLayer("App").mayNotAccessAnyLayer()
            .withOptionalLayers(true);

    @ArchTest
    static final ArchRule the_last_flag_requires_the_layers = layeredArchitecture()
            .consideringOnlyDependenciesInLayers()
            .layer("App").definedBy("..app..")
            .layer("Lib").definedBy("..lib..")
            .layer("Web").definedBy("..web..")
            .whereLayer("App").mayNotAccessAnyLayer()
            .withOptionalLayers(true)
            .withOptionalLayers(false);

    @ArchTest
    static final ArchRule an_empty_should_is_an_empty_layer = layeredArchitecture()
            .consideringOnlyDependenciesInLayers()
            .layer("App").definedBy("..app..")
            .layer("Lib").definedBy("..lib..")
            .layer("Web").definedBy("..web..")
            .whereLayer("App").mayNotAccessAnyLayer()
            .allowEmptyShould(true);

    @ArchTest
    static final ArchRule the_flag_after_the_reason_makes_the_layers_optional = layeredArchitecture()
            .consideringOnlyDependenciesInLayers()
            .layer("App").definedBy("..app..")
            .layer("Lib").definedBy("..lib..")
            .layer("Web").definedBy("..web..")
            .whereLayer("App").mayNotAccessAnyLayer()
            .because("the app is new")
            .allowEmptyShould(true);

    @ArchTest
    static final ArchRule the_flag_after_the_reason_requires_the_layers = layeredArchitecture()
            .consideringOnlyDependenciesInLayers()
            .layer("App").definedBy("..app..")
            .layer("Lib").definedBy("..lib..")
            .layer("Web").definedBy("..web..")
            .whereLayer("App").mayNotAccessAnyLayer()
            .withOptionalLayers(true)
            .because("the app is new")
            .allowEmptyShould(false);
}
