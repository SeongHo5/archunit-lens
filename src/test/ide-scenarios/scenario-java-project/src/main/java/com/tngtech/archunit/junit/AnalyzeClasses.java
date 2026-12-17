package com.tngtech.archunit.junit;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

// A stub of the ArchUnit annotation that gives the rules of a class their execution path.
@Retention(RetentionPolicy.RUNTIME)
public @interface AnalyzeClasses {
    String[] packages() default {};

    Class<?>[] packagesOf() default {};

    Class<?>[] importOptions() default {};
}
