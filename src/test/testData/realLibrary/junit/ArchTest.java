package com.tngtech.archunit.junit;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

// The archunit-junit artifacts are not on the real-library fixture, only the archunit artifact is. This stub stands
// in for the marker annotation; retention and targets mirror ArchUnit 1.4.1.
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.FIELD, ElementType.METHOD})
public @interface ArchTest {
}
