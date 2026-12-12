package com.example.domain;

import com.example.infrastructure.InfraRuntime;

public class LocalVariableAnnotation {
    int run() {
        @InfraRuntime int count = 1;
        return count;
    }
}
