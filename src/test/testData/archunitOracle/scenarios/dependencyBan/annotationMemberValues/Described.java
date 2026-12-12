package com.example.shared;

import com.example.infrastructure.InfraNested;

public @interface Described {
    Class<?> type() default Object.class;

    Class<?>[] types() default {};

    InfraNested[] nested() default {};
}
