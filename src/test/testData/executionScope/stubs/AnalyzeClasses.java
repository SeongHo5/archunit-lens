package com.tngtech.archunit.junit;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

@Retention(RetentionPolicy.RUNTIME)
public @interface AnalyzeClasses {
    String[] packages() default {};

    Class<?>[] packagesOf() default {};

    Class<?>[] importOptions() default {};
}
