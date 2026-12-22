package com.tngtech.archunit.library;

import com.tngtech.archunit.lang.ArchRule;

/** Stub of the ArchUnit 1.4.1 methods that a layer rule is written with; LayerRuleSpecReferenceTest reads the real ones. */
public final class Architectures {
    private Architectures() {
    }

    public static LayeredArchitecture.DependencySettings layeredArchitecture() {
        return null;
    }

    public static OnionArchitecture onionArchitecture() {
        return null;
    }

    public static final class LayeredArchitecture implements ArchRule {
        public LayerDefinition layer(String name) { return null; }
        public LayerDefinition optionalLayer(String name) { return null; }
        public LayerDependencySpecification whereLayer(String name) { return null; }
        public LayeredArchitecture withOptionalLayers(boolean optionalLayers) { return null; }
        public LayeredArchitecture ignoreDependency(Class<?> origin, Class<?> target) { return null; }
        public LayeredArchitecture ignoreDependency(String originFullyQualifiedClassName, String targetFullyQualifiedClassName) { return null; }
        public LayeredArchitecture as(String newDescription) { return null; }
        public ArchRule because(String reason) { return null; }
        public ArchRule allowEmptyShould(boolean allowEmptyShould) { return null; }

        public final class LayerDefinition {
            public LayeredArchitecture definedBy(String... packageIdentifiers) { return null; }
        }

        public final class LayerDependencySpecification {
            public LayeredArchitecture mayNotBeAccessedByAnyLayer() { return null; }
            public LayeredArchitecture mayOnlyBeAccessedByLayers(String... layerNames) { return null; }
            public LayeredArchitecture mayNotAccessAnyLayer() { return null; }
            public LayeredArchitecture mayOnlyAccessLayers(String... layerNames) { return null; }
        }

        public static final class DependencySettings {
            public LayeredArchitecture consideringAllDependencies() { return null; }
            public LayeredArchitecture consideringOnlyDependenciesInLayers() { return null; }
            public LayeredArchitecture consideringOnlyDependenciesInAnyPackage(String packageIdentifier, String... furtherPackageIdentifiers) { return null; }
        }
    }

    public static final class OnionArchitecture implements ArchRule {
        public OnionArchitecture domainModels(String... packageIdentifiers) { return null; }
        public OnionArchitecture domainServices(String... packageIdentifiers) { return null; }
        public OnionArchitecture applicationServices(String... packageIdentifiers) { return null; }
        public OnionArchitecture adapter(String name, String... packageIdentifiers) { return null; }
        public OnionArchitecture withOptionalLayers(boolean optionalLayers) { return null; }
        public OnionArchitecture ignoreDependency(Class<?> origin, Class<?> target) { return null; }
        public OnionArchitecture ignoreDependency(String origin, String target) { return null; }
        public OnionArchitecture as(String newDescription) { return null; }
        public OnionArchitecture because(String reason) { return null; }
        public ArchRule allowEmptyShould(boolean allowEmptyShould) { return null; }
    }
}
