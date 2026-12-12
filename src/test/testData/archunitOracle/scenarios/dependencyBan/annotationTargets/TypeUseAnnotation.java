package com.example.domain;

import com.example.infrastructure.InfraTypeUse;

public class TypeUseAnnotation {
    @InfraTypeUse String name;

    @InfraTypeUse String describe() {
        return name;
    }
}
