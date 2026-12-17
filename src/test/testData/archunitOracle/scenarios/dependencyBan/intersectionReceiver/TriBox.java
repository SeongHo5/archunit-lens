package com.example.shared;

import com.example.infrastructure.InfraSubApi;

public class TriBox<T extends SharedPort & OtherPort & InfraSubApi> {
    public T get() {
        return null;
    }
}
