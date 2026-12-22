import com.example.app.data.Table;
import com.example.app.model.Stored;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.library.Architectures.onionArchitecture;

// The calls of an onion architecture that change no part (#168): ignored dependencies, optional layers, and the calls that
// change the rule description. Constants and an adapter without a name are read like any other text.
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    private static final String WEB = "web";
    private static final String APP = "com.example.app";

    @ArchTest
    static final ArchRule constants_name_adapters_and_packages = onionArchitecture()
            .domainModels(APP + ".model..")
            .domainServices(APP + ".service..")
            .applicationServices(APP + ".application..")
            .adapter(WEB, APP + ".web..")
            .adapter("", "..data..")
            .because("the core is " + "independent");

    @ArchTest
    static final ArchRule ignored_by_class = onionArchitecture()
            .domainModels("..model..")
            .domainServices("..service..")
            .applicationServices("..application..")
            .adapter("web", "..web..")
            .adapter("data", "..data..")
            .ignoreDependency(Stored.Entry.class, Table.class);

    @ArchTest
    static final ArchRule ignored_by_name = onionArchitecture()
            .domainModels("..model..")
            .domainServices("..service..")
            .applicationServices("..application..")
            .adapter("web", "..web..")
            .adapter("data", "..data..")
            .ignoreDependency("com.example.app.web.Report", "com.example.app.data.Table")
            .ignoreDependency("com.example.app.model.Stored.Entry", "com.example.app.data.Table");

    @ArchTest
    static final ArchRule ignored_before_the_parts = onionArchitecture()
            .ignoreDependency("com.example.app.web.Report", "com.example.app.data.Table")
            .domainModels("..model..")
            .domainServices("..service..")
            .applicationServices("..application..")
            .adapter("web", "..web..")
            .adapter("data", "..data..");

    @ArchTest
    static final ArchRule optional_layers = onionArchitecture()
            .domainModels("..model..")
            .domainServices("..service..")
            .applicationServices("..application..")
            .adapter("web", "..web..")
            .adapter("data", "..data..")
            .withOptionalLayers(true);

    @ArchTest
    static final ArchRule an_empty_should_is_allowed_before_the_reason = onionArchitecture()
            .domainModels("..model..")
            .domainServices("..service..")
            .applicationServices("..application..")
            .adapter("web", "..web..")
            .adapter("data", "..data..")
            .allowEmptyShould(true)
            .because("the core is independent")
            .allowEmptyShould(false);

    @ArchTest
    static final ArchRule an_empty_should_is_allowed_after_the_reason = onionArchitecture()
            .domainModels("..model..")
            .domainServices("..service..")
            .applicationServices("..application..")
            .adapter("web", "..web..")
            .adapter("data", "..data..")
            .because("the core is independent")
            .allowEmptyShould(true)
            .because("adapters change");

    @ArchTest
    static final ArchRule described = onionArchitecture()
            .domainModels("..model..")
            .domainServices("..service..")
            .applicationServices("..application..")
            .adapter("web", "..web..")
            .adapter("data", "..data..")
            .as("The onion of the app");

    @ArchTest
    static final ArchRule described_with_a_reason = onionArchitecture()
            .domainModels("..model..")
            .domainServices("..service..")
            .applicationServices("..application..")
            .adapter("web", "..web..")
            .adapter("data", "..data..")
            .withOptionalLayers(true)
            .as("The onion of the app")
            .because("the core is independent");

    @ArchTest
    static final ArchRule described_after_the_reason = onionArchitecture()
            .domainModels("..model..")
            .domainServices("..service..")
            .applicationServices("..application..")
            .adapter("web", "..web..")
            .adapter("data", "..data..")
            .because("the core is independent")
            .as("The onion of the app");
}
