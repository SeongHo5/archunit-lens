import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.library.Architectures.onionArchitecture;

// Which layers of an onion architecture ArchUnit reports as empty (#168). A part that no call defines, or that is defined
// without a package, is a layer without a class, and only withOptionalLayers(...) or allowEmptyShould(...) lets it be empty.
// The access of the model to the web adapter is the control that the rules are evaluated.
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule undefined_parts_are_empty = onionArchitecture()
            .domainModels("..model..")
            .adapter("web", "..web..");

    @ArchTest
    static final ArchRule undefined_parts_are_optional = onionArchitecture()
            .domainModels("..model..")
            .adapter("web", "..web..")
            .withOptionalLayers(true);

    @ArchTest
    static final ArchRule parts_without_a_package_are_empty = onionArchitecture()
            .domainModels("..model..")
            .domainServices()
            .applicationServices()
            .adapter("web", "..web..")
            .adapter("mail");

    @ArchTest
    static final ArchRule parts_without_a_package_are_optional = onionArchitecture()
            .domainModels("..model..")
            .domainServices()
            .applicationServices()
            .adapter("web", "..web..")
            .adapter("mail")
            .withOptionalLayers(true);

    @ArchTest
    static final ArchRule the_last_definition_has_no_package = onionArchitecture()
            .domainModels("..model..")
            .domainServices("..model..")
            .domainServices()
            .adapter("web", "..web..")
            .adapter("mail", "..model..")
            .adapter("mail");

    @ArchTest
    static final ArchRule parts_without_a_class_are_empty = onionArchitecture()
            .domainModels("..model..")
            .domainServices("..service..")
            .applicationServices("..application..")
            .adapter("web", "..web..")
            .adapter("Data access", "..data..", "..jpa..");

    @ArchTest
    static final ArchRule no_adapter = onionArchitecture()
            .domainModels("..model..")
            .domainServices("..web..");

    @ArchTest
    static final ArchRule no_part = onionArchitecture();

    @ArchTest
    static final ArchRule no_part_is_optional = onionArchitecture()
            .withOptionalLayers(true);

    @ArchTest
    static final ArchRule the_last_flag_requires_the_layers = onionArchitecture()
            .domainModels("..model..")
            .adapter("web", "..web..")
            .withOptionalLayers(true)
            .withOptionalLayers(false);

    @ArchTest
    static final ArchRule an_empty_should_is_an_empty_layer = onionArchitecture()
            .domainModels("..model..")
            .adapter("web", "..web..")
            .allowEmptyShould(true);

    @ArchTest
    static final ArchRule the_reason_keeps_the_flag = onionArchitecture()
            .domainModels("..model..")
            .adapter("web", "..web..")
            .withOptionalLayers(true)
            .because("the app is new");

    @ArchTest
    static final ArchRule the_description_keeps_the_flag = onionArchitecture()
            .domainModels("..model..")
            .adapter("web", "..web..")
            .withOptionalLayers(true)
            .as("The new app");

    @ArchTest
    static final ArchRule the_flag_after_the_reason_makes_the_layers_optional = onionArchitecture()
            .domainModels("..model..")
            .adapter("web", "..web..")
            .because("the app is new")
            .allowEmptyShould(true);

    @ArchTest
    static final ArchRule the_flag_after_the_reason_requires_the_layers = onionArchitecture()
            .domainModels("..model..")
            .adapter("web", "..web..")
            .withOptionalLayers(true)
            .because("the app is new")
            .allowEmptyShould(false);
}
