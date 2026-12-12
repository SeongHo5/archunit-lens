package com.tngtech.archunit.junit;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

// Stands in for the scope annotation of the archunit-junit artifacts, which are not oracle dependencies, with the
// attributes of ArchUnit 1.4.1 that ArchUnit Lens reads. The oracle evaluates every compiled scenario class and
// ignores it; ArchUnit Lens takes the scope of a scenario's rules from it.
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface AnalyzeClasses {
    String[] packages() default {};

    Class<?>[] packagesOf() default {};

    boolean wholeClasspath() default false;
}
