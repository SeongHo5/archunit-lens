package com.example.access;

// A final field as resource: SubRes.close().
public class FieldResourceReference {
    private final SubRes resource = new SubRes();

    void use() {
        try (resource) {
            resource.hashCode();
        }
    }
}
