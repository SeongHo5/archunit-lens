import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.library.Architectures.onionArchitecture;

// The parts of an onion architecture (#168): each inner part may be accessed only by the parts around it, an adapter by no
// other class, and the classes in no part, such as those of config, access no part at all.
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule all_parts = onionArchitecture()
            .domainModels("..domain.model..")
            .domainServices("..domain.service..")
            .applicationServices("..application..")
            .adapter("rest", "..adapter.rest..")
            .adapter("mail", "..adapter.mail..");

    @ArchTest
    static final ArchRule parts_in_another_order = onionArchitecture()
            .adapter("mail", "..adapter.mail..")
            .applicationServices("..application..")
            .adapter("rest", "..adapter.rest..")
            .domainServices("..domain.service..")
            .domainModels("..domain.model..");

    @ArchTest
    static final ArchRule several_packages_of_a_part = onionArchitecture()
            .domainModels("..domain.model..", "..shared..")
            .domainServices("..domain.service..")
            .applicationServices("..application..")
            .adapter("outside", "..adapter.rest..", "..adapter.mail..");

    @ArchTest
    static final ArchRule the_last_definition_of_a_part_counts = onionArchitecture()
            .domainModels("..config..")
            .domainServices("..shared..")
            .applicationServices("..adapter..")
            .domainModels("..domain.model..")
            .domainServices("..domain.service..")
            .applicationServices("..application..")
            .adapter("rest", "..adapter.rest..")
            .adapter("mail", "..adapter.mail..");

    @ArchTest
    static final ArchRule the_last_definition_of_an_adapter_counts = onionArchitecture()
            .domainModels("..domain.model..")
            .domainServices("..domain.service..")
            .applicationServices("..application..")
            .adapter("rest", "..config..")
            .adapter("mail", "..adapter.mail..")
            .adapter("rest", "..adapter.rest..");

    @ArchTest
    static final ArchRule an_adapter_may_be_part_of_another_one = onionArchitecture()
            .domainModels("..domain.model..")
            .domainServices("..domain.service..")
            .applicationServices("..application..")
            .adapter("rest", "..adapter.rest..", "..adapter.mail..")
            .adapter("mail", "..adapter.mail..");

    @ArchTest
    static final ArchRule a_rule_without_an_application = onionArchitecture()
            .domainModels("..domain.model..")
            .domainServices("..domain.service..")
            .adapter("rest", "..adapter.rest..")
            .adapter("mail", "..adapter.mail..")
            .withOptionalLayers(true);
}
