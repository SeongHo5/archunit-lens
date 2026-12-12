package com.example.shared;

import com.example.infrastructure.Infra;

public @interface DescribedByDefault {
    Class<?> type() default Infra.class;
}
