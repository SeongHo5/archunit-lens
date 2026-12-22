import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.library.Architectures.onionArchitecture;

// A class in two parts (#168) may access what either of them may, and may be accessed only by the classes that both of them
// allow.
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule services_are_in_the_model = onionArchitecture()
            .domainModels("..core..")
            .domainServices("..core.service..")
            .applicationServices("..application..")
            .adapter("web", "..web..");

    @ArchTest
    static final ArchRule application_is_an_adapter = onionArchitecture()
            .domainModels("..core..")
            .domainServices("..core.service..")
            .applicationServices("..application..")
            .adapter("web", "..web..", "..application..");

    @ArchTest
    static final ArchRule two_adapters_share_a_package = onionArchitecture()
            .domainModels("..core..")
            .adapter("web", "..web..")
            .adapter("other", "..web..", "..application..")
            .withOptionalLayers(true);
}
