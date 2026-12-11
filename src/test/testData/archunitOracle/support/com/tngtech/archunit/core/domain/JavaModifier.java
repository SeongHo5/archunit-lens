package com.tngtech.archunit.core.domain;

// Stands in for ArchUnit's JavaModifier in the ArchUnit Lens fixture, which has no ArchUnit on its class path,
// so that haveModifier(JavaModifier.FINAL) resolves there. The oracle loads its rule classes through a
// parent-first class loader, so the rules run against the real JavaModifier of ArchUnit 1.4.1.
public enum JavaModifier {
    FINAL
}
