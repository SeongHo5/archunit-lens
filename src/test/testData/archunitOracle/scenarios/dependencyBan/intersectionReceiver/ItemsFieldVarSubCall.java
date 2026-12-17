package com.example.domain;

import com.example.infrastructure.InfraSubApi;
import com.example.shared.Api;
import com.example.shared.ItemsBox;

// The same receiver calls sub(), which InfraSubApi declares, so javac records InfraSubApi.
public class ItemsFieldVarSubCall {
    void use(Object value) {
        var both = (Api & InfraSubApi) value;
        var box = new ItemsBox<>(both);
        box.items[0].sub();
    }
}
