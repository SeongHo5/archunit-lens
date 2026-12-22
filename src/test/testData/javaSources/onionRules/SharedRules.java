package com.example.rules;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.library.Architectures.OnionArchitecture;
import static com.tngtech.archunit.library.Architectures.onionArchitecture;
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "com.example") class SharedRules {
    @ArchTest static final OnionArchitecture onion = onionArchitecture()
            .domainModels("..model..").adapter("web", "..web..").withOptionalLayers(true);
    @ArchTest static final ArchRule tolerant = onion.ignoreDependency("com.example.model.Order", "com.example.web.Page");
    @ArchTest static final ArchRule own_chain = onionArchitecture()
            .domainModels("..model..").adapter("web", "..web..").withOptionalLayers(true);
    @ArchTest private static final OnionArchitecture unused = onionArchitecture()
            .domainModels("..model..").adapter("web", "..web..").withOptionalLayers(true);
}
