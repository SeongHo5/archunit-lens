package com.example.access;

// Res.close()
public class SingleResource {
    void use() {
        try (Res resource = new Res()) {
            resource.hashCode();
        }
    }
}
