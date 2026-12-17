package com.example;

// Impossible with real ArchUnit: ArchRuleDefinition is final with a private constructor, so javac rejects this
// subclass. It exists only to resolve a static entry point through an inheriting class in the PSI fixture.
public class RealRoots extends com.tngtech.archunit.lang.syntax.ArchRuleDefinition {}
