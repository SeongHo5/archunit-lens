package com.example.model;

import com.example.annotation.Untargeted;

public record AnnotatedAccessor(long value) {
    @Untargeted
    public long value() {
        return value;
    }
}
