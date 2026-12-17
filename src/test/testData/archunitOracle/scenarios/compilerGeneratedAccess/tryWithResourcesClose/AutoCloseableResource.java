package com.example.access;

// AutoCloseable.close(), not Res.close()
public class AutoCloseableResource {
    void use() throws Exception {
        try (AutoCloseable resource = new Res()) {
            resource.hashCode();
        }
    }
}
