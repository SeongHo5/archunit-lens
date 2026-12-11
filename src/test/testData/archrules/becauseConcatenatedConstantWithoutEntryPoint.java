package com.rules;

import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.library.Architectures.layeredArchitecture;

class LayerRules {
    @ArchTest
    static final ArchRule layers_are_respected = layeredArchitecture().consideringAllDependencies()
            .layer("Service").definedBy("..service..")
            .whereLayer("Service").mayNotBeAccessedByAnyLayer()
            .because("Why: " + com.rules.ReasonConstants.LAYERS);
}
