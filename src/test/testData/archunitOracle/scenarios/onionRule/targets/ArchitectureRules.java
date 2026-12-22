import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.library.Architectures.onionArchitecture;

// The classes that an access to a part of an onion architecture can point to (#168): classes of the JDK, which are not
// imported and so are never checked for who accesses them, arrays, and what javac writes for an enum switch and numbers.
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule jdk_in_a_part_is_not_imported = onionArchitecture()
            .domainModels("java.time..")
            .domainServices("..internal..")
            .withOptionalLayers(true);

    @ArchTest
    static final ArchRule internal_is_a_model = onionArchitecture()
            .domainModels("..internal..")
            .withOptionalLayers(true);

    @ArchTest
    static final ArchRule ignored_element_of_an_array = onionArchitecture()
            .domainModels("..internal..")
            .withOptionalLayers(true)
            .ignoreDependency("com.example.app.HoldsArray", "com.example.internal.Secret");

    @ArchTest
    static final ArchRule ignored_switch = onionArchitecture()
            .domainModels("..internal..")
            .withOptionalLayers(true)
            .ignoreDependency("com.example.app.SwitchesOnStatus", "com.example.internal.Status");

    @ArchTest
    static final ArchRule ignored_switch_with_its_generated_class = onionArchitecture()
            .domainModels("..internal..")
            .withOptionalLayers(true)
            .ignoreDependency("com.example.app.SwitchesOnStatus", "com.example.internal.Status")
            .ignoreDependency("com.example.app.SwitchesOnStatus$1", "com.example.internal.Status");
}
