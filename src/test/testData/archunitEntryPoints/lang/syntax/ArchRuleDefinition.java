package com.tngtech.archunit.lang.syntax;

import com.tngtech.archunit.lang.syntax.elements.GivenClasses;

// Intentionally minimal stub: root names and arities mirror ArchUnit 1.4.1, but several roots are missing (priority,
// noClass, noMembers, noCodeUnits, noConstructors) and the fluent DSL is incomplete. Like the real class, it is final
// with a private constructor. RealLibraryInspectionTest covers the real compiled signatures.
public final class ArchRuleDefinition {
    private ArchRuleDefinition() {}

    public static GivenClasses classes() { return null; }
    public static GivenClasses noClasses() { return null; }
    public static Object members() { return null; }
    public static Object fields() { return null; }
    public static Object noFields() { return null; }
    public static Object codeUnits() { return null; }
    public static Object constructors() { return null; }
    public static Object methods() { return null; }
    public static Object noMethods() { return null; }
    public static Object theClass(String name) { return null; }
}
