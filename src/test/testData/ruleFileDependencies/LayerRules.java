package com.example.rules;

import com.example.helpers.LayerNames;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import static com.example.helpers.LayerHelpers.*;
import static com.tngtech.archunit.library.Architectures.*;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class LayerRules {
    @ArchTest
    static final ArchRule layers = layeredArchitecture().consideringAllDependencies()
            .layer("Service").definedBy(LayerNames.PACKAGE)
            .whereLayer("Service").mayNotBeAccessedByAnyLayer();
}
