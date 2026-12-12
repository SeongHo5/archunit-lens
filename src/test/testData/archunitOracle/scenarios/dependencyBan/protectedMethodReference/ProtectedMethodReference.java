package com.example.domain;

import com.example.shared.SharedBase;

public class ProtectedMethodReference extends SharedBase {
    Runnable task() {
        return this::work;
    }
}
