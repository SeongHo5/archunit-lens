package com.example.domain;

import com.example.shared.Resources;

public class TryWithResources {
    void use() {
        try (var resource = Resources.open()) {
            resource.hashCode();
        }
    }
}
