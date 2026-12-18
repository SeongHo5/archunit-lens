package com.tngtech.archunit.lang.syntax;

import com.tngtech.archunit.lang.Priority;
import com.tngtech.archunit.lang.syntax.elements.GivenClasses;

// Intentionally minimal stub: the root names and arities, and the methods of Creator, mirror ArchUnit 1.4.1, but the
// fluent DSL is incomplete and most roots return Object. Like the real class, it is final with a private constructor.
// RealLibraryInspectionTest covers the real compiled signatures.
public final class ArchRuleDefinition {
    private ArchRuleDefinition() {}

    public static Object all(Object classesTransformer) { return null; }
    public static Object no(Object classesTransformer) { return null; }
    public static Creator priority(Priority priority) { return null; }
    public static GivenClasses classes() { return null; }
    public static GivenClasses noClasses() { return null; }
    public static Object theClass(Class<?> clazz) { return null; }
    public static Object theClass(String name) { return null; }
    public static Object noClass(Class<?> clazz) { return null; }
    public static Object noClass(String name) { return null; }
    public static Object members() { return null; }
    public static Object noMembers() { return null; }
    public static Object fields() { return null; }
    public static Object noFields() { return null; }
    public static Object codeUnits() { return null; }
    public static Object noCodeUnits() { return null; }
    public static Object constructors() { return null; }
    public static Object noConstructors() { return null; }
    public static Object methods() { return null; }
    public static Object noMethods() { return null; }

    public static final class Creator {
        private Creator() {}

        public GivenClasses classes() { return null; }
        public GivenClasses noClasses() { return null; }
        public Object members() { return null; }
        public Object noMembers() { return null; }
        public Object fields() { return null; }
        public Object noFields() { return null; }
        public Object codeUnits() { return null; }
        public Object noCodeUnits() { return null; }
        public Object constructors() { return null; }
        public Object noConstructors() { return null; }
        public Object methods() { return null; }
        public Object noMethods() { return null; }
        public Object all(Object classesTransformer) { return null; }
        public Object no(Object classesTransformer) { return null; }
        public Object theClass(Class<?> clazz) { return null; }
        public Object theClass(String name) { return null; }
        public Object noClass(Class<?> clazz) { return null; }
        public Object noClass(String name) { return null; }
    }
}
