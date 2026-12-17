package com.tngtech.archunit.junit;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

// Stands in for the marker annotation of the archunit-junit artifacts, which are not oracle dependencies.
// Retention and targets mirror ArchUnit 1.4.1; the oracle only uses it to find the rule fields.
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.FIELD, ElementType.METHOD})
public @interface ArchTest {
}
