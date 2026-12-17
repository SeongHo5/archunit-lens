package com.example.shared;

import com.example.infrastructure.InfraResource;

public class Resources {
    public static InfraResource open() {
        return new InfraResource();
    }

    public static AutoCloseable openAny() {
        return new InfraResource();
    }
}
