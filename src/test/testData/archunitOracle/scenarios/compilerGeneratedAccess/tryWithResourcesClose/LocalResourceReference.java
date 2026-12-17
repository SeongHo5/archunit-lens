package com.example.access;

// A resource variable reference is closed through its static type: Res.close().
public class LocalResourceReference {
    void use() {
        Res resource = new Res();
        try (resource) {
            resource.hashCode();
        }
    }
}
