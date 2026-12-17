package com.example.selector.annotation;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

@Audited
@Retention(RetentionPolicy.RUNTIME)
public @interface Traced {
}
