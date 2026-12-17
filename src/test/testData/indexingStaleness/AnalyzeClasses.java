package com.tngtech.archunit.junit;

public @interface AnalyzeClasses {
    String[] packages() default {};

    Class<?>[] packagesOf() default {};
}
