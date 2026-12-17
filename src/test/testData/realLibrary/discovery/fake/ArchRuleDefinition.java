package com.example.fake;

import com.tngtech.archunit.lang.syntax.elements.GivenClasses;

// Same simple name as the real entry point, but project-owned: ArchUnit Lens must not treat its roots as ArchUnit's.
public final class ArchRuleDefinition {
    private ArchRuleDefinition() {}

    public static GivenClasses classes() { return null; }
}
