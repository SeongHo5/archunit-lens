package com.example.annotations;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

@Marker
@java.lang.annotation.Target(ElementType.PACKAGE)
@Retention(RetentionPolicy.RUNTIME)
public @interface Composed {
}
