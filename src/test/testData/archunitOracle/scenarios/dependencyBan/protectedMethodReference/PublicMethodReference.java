package com.example.domain;

import com.example.shared.SharedBase;

public class PublicMethodReference extends SharedBase {
    Runnable task() {
        return this::publicWork;
    }
}
