package com.example.shared;

import com.example.infrastructure.InfraSubApi;

public class MultiBox<T extends SharedPort & InfraSubApi> {
    public T get() {
        return null;
    }
}
