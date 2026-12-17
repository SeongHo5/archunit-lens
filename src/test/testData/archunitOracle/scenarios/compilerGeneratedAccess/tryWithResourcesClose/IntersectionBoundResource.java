package com.example.access;

// The erasure of the type variable is Object, which is not AutoCloseable, so javac casts the resource to
// AutoCloseable: AutoCloseable.close()
public class IntersectionBoundResource {
    <T extends Object & AutoCloseable> void use(T resource) throws Exception {
        try (resource) {
            resource.hashCode();
        }
    }
}
