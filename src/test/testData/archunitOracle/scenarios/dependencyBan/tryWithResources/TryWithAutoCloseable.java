package com.example.domain;

import com.example.shared.Resources;

public class TryWithAutoCloseable {
    void use() throws Exception {
        try (AutoCloseable resource = Resources.openAny()) {
            resource.hashCode();
        }
    }
}
