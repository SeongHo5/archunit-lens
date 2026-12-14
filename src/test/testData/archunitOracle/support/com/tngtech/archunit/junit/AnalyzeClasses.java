package com.tngtech.archunit.junit;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

// Stands in for the annotation of the archunit-junit artifacts, which are not oracle dependencies. The rule classes
// carry it so that ArchUnit Lens sees a test class that runs their rules and takes the scope of those rules from it;
// the oracle imports the target classes itself and never reads it.
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface AnalyzeClasses {
    String[] packages() default {};
}
