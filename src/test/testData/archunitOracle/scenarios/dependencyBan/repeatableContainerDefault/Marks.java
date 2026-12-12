package com.example.shared;

import com.example.infrastructure.InfraOrigin;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

@Retention(RetentionPolicy.RUNTIME)
public @interface Marks {
    Mark[] value();

    Class<?> origin() default InfraOrigin.class;
}
