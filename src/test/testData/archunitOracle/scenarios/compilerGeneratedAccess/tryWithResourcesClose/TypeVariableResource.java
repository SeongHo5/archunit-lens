package com.example.access;

// The erasure of the type variable: SubRes.close()
public class TypeVariableResource {
    <T extends SubRes> void use(T resource) {
        try (resource) {
            resource.hashCode();
        }
    }
}
