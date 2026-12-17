package com.tngtech.archunit.junit;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

// The archunit-junit artifacts are not on the real-library fixture, only the archunit artifact is. This stub stands
// in for the scope annotation with the attributes of ArchUnit 1.4.1 that ArchUnit Lens reads; locations and
// importOptions are left out because the fixtures never use them.
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface AnalyzeClasses {
    String[] packages() default {};

    Class<?>[] packagesOf() default {};

    boolean wholeClasspath() default false;
}
