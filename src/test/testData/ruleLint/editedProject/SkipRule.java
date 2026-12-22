package com.example.lint;

import com.tngtech.archunit.junit.ArchIgnore;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

@Retention(RetentionPolicy.RUNTIME)
@ArchIgnore
public @interface SkipRule {
}
