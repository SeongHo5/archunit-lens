package com.example.domain;

import com.example.infrastructure.InfraKind;

public @interface DomainKinded {
    InfraKind kind() default InfraKind.FIRST;
}
