package com.example.shared;

import com.example.infrastructure.InfraSubApi;

public class InfraFirstBox<T extends InfraSubApi & SharedPort> {
    public T get() {
        return null;
    }
}
