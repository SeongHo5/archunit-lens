package com.example.rules;

import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.library.Architectures;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class OnionRules {
    @ArchTest
    private static final Architectures.OnionArchitecture onion = Architectures.onionArchitecture().domainModels("..model..");

    static class Relaxed extends com.example.lib.OnionBase {
        static { onion.withOptionalLayers(true); }
    }
}
