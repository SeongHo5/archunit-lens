package com.example.rules;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.library.Architectures.OnionArchitecture;
import lombok.Getter;
import static com.tngtech.archunit.library.Architectures.onionArchitecture;
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "com.example") class ExposedRules {
    @ArchTest @Getter private static final OnionArchitecture exposed = onionArchitecture()
            .domainModels("..model..").adapter("web", "..web..").withOptionalLayers(true);
    @ArchTest private static final OnionArchitecture hidden = onionArchitecture()
            .domainModels("..model..").adapter("web", "..web..").withOptionalLayers(true);
}
