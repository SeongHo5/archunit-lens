package com.example.domain;

import com.example.infrastructure.Infra;

public @interface DomainDescribed {
    Class<?> type() default Infra.class;
}
