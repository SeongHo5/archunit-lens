import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.library.Architectures.LayeredArchitecture;
import com.tngtech.archunit.library.Architectures.OnionArchitecture;

import static com.tngtech.archunit.library.Architectures.layeredArchitecture;
import static com.tngtech.archunit.library.Architectures.onionArchitecture;

// Fields declared as the rule type of Architectures, whose calls change the object of the field or share its layers (#168).
// ArchUnit evaluates a rule after every field of its class is initialized, so the call of another field counts as well. The
// rules of one kind have the same initializer, and those named "alone" are the control: no other code can change them.
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule onion_alone = onionArchitecture()
            .domainModels("..model..").adapter("web", "..web..").withOptionalLayers(true);

    @ArchTest
    private static final OnionArchitecture onion_that_nothing_uses = onionArchitecture()
            .domainModels("..model..").adapter("web", "..web..").withOptionalLayers(true);

    @ArchTest
    static final OnionArchitecture onion_that_another_field_relaxes = onionArchitecture()
            .domainModels("..model..").adapter("web", "..web..").withOptionalLayers(true);

    @ArchTest
    static final ArchRule relaxes_an_onion = onion_that_another_field_relaxes
            .ignoreDependency("com.example.shop.model.Order", "com.example.shop.web.Page");

    @ArchTest
    private static final OnionArchitecture onion_that_a_copy_relaxes = onionArchitecture()
            .domainModels("..model..").adapter("web", "..web..").withOptionalLayers(true);

    @ArchTest
    static final ArchRule relaxes_a_copy = onion_that_a_copy_relaxes.as("copy")
            .ignoreDependency("com.example.shop.model.Order", "com.example.shop.web.Page");

    @ArchTest
    private static final OnionArchitecture onion_that_another_field_redefines = onionArchitecture()
            .domainModels("..model..").adapter("web", "..web..").withOptionalLayers(true);

    @ArchTest
    static final ArchRule redefines_an_adapter = onion_that_another_field_redefines.adapter("web", "..other..");

    @ArchTest
    private static final OnionArchitecture onion_that_a_method_relaxes = onionArchitecture()
            .domainModels("..model..").adapter("web", "..web..").withOptionalLayers(true);

    static {
        relax(onion_that_a_method_relaxes);
    }

    @ArchTest
    static final ArchRule layers_alone = layeredArchitecture().consideringAllDependencies()
            .layer("Web").definedBy("..web..").whereLayer("Web").mayNotBeAccessedByAnyLayer();

    @ArchTest
    private static final LayeredArchitecture layers_that_nothing_uses = layeredArchitecture().consideringAllDependencies()
            .layer("Web").definedBy("..web..").whereLayer("Web").mayNotBeAccessedByAnyLayer();

    @ArchTest
    static final LayeredArchitecture layers_that_other_files_can_use = layeredArchitecture().consideringAllDependencies()
            .layer("Web").definedBy("..web..").whereLayer("Web").mayNotBeAccessedByAnyLayer();

    @ArchTest
    private static final LayeredArchitecture layers_that_another_field_redefines = layeredArchitecture().consideringAllDependencies()
            .layer("Web").definedBy("..web..").whereLayer("Web").mayNotBeAccessedByAnyLayer();

    @ArchTest
    static final ArchRule redefines_a_layer = layers_that_another_field_redefines.layer("Web").definedBy("..other..");

    // ignoreDependency(...) of a layered architecture changes only the copy that it returns.
    @ArchTest
    private static final LayeredArchitecture layers_that_another_field_copies = layeredArchitecture().consideringAllDependencies()
            .layer("Web").definedBy("..web..").whereLayer("Web").mayNotBeAccessedByAnyLayer();

    @ArchTest
    static final ArchRule relaxes_a_copy_of_the_layers = layers_that_another_field_copies
            .ignoreDependency("com.example.shop.model.Order", "com.example.shop.web.Page");

    private static void relax(OnionArchitecture onion) {
        onion.ignoreDependency("com.example.shop.model.Order", "com.example.shop.web.Page");
    }
}
