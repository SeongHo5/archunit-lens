package com.example.domain;

import com.example.infrastructure.InfraSubApi;
import com.example.shared.Api;
import com.example.shared.ItemsBox;

// The same receiver calls sub(), which InfraSubApi declares, so javac records InfraSubApi.
public class ItemsFieldSubCall {
    void use(Object value) {
        var box = new ItemsBox<>((Api & InfraSubApi) value);
        box.items[0].sub();
    }
}
