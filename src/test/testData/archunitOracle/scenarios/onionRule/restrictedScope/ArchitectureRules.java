import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.library.Architectures.onionArchitecture;

// A test that does not import every package (#168). Each constraint of an onion architecture is on who may access a part, so
// ArchUnit checks it on the imported classes of the part, and finds those that access them also among the classes that it
// only reads from the class path.
@com.tngtech.archunit.junit.AnalyzeClasses(packages = {"com.example.app.model", "com.example.app.web", "com.example.app.data"})
class ArchitectureRules {
    @ArchTest
    static final ArchRule onion = onionArchitecture()
            .domainModels("..model..")
            .domainServices("..service..")
            .applicationServices("..application..")
            .adapter("web", "..web..")
            .adapter("data", "..data..")
            .withOptionalLayers(true);
}
