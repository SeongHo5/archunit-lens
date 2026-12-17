package com.example.access;

// SubRes.close(), then Res.close(): each resource is closed through its own static type.
public class MultipleResources {
    void use() {
        try (Res first = new Res(); SubRes second = new SubRes()) {
            first.hashCode();
            second.hashCode();
        }
    }
}
