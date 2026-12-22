package com.example.model;

import com.example.annotation.Untargeted;

public record ExplicitAccessor(@Untargeted long value) {
    public long value() {
        return value;
    }
}
