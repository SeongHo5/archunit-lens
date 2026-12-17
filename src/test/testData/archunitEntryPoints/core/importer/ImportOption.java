package com.tngtech.archunit.core.importer;

/**
 * Stub of the ArchUnit 1.4.1 ImportOption interface with its built-in option classes, which ArchUnit Lens recognizes
 * by fully qualified name. includes(Location) is left out because no fixture calls it.
 */
public interface ImportOption {
    final class DoNotIncludeTests implements ImportOption {
    }

    final class OnlyIncludeTests implements ImportOption {
    }

    final class DoNotIncludeGradleTestFixtures implements ImportOption {
    }

    final class DoNotIncludeJars implements ImportOption {
    }

    final class DoNotIncludeArchives implements ImportOption {
    }

    final class DoNotIncludePackageInfos implements ImportOption {
    }
}
