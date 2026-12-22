package com.google.inject;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

// Stands in for com.google.inject.Inject, which ArchUnit names by its qualified name only.
@Retention(RetentionPolicy.RUNTIME)
public @interface Inject {
}
