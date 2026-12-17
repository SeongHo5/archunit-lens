package com.example.annotations;

import java.lang.annotation.Repeatable;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

@Repeatable(Foos.class)
@Retention(RetentionPolicy.RUNTIME)
public @interface Foo {
}
