package com.example.service;

import com.example.annotations.Internal;

public enum Status {
    ACTIVE;

    @Internal
    public String describe() {
        return name();
    }
}
