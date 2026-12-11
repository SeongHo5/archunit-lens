package com.example.shared;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

public class Outer {
    @Retention(RetentionPolicy.RUNTIME)
    public @interface Nested {
    }
}
