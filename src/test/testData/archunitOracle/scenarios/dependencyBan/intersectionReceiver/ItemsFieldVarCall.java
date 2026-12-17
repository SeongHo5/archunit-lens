package com.example.domain;

import com.example.infrastructure.InfraSubApi;
import com.example.shared.Api;
import com.example.shared.ItemsBox;

// The diamond infers T as the written type Api & InfraSubApi of the variable, so an element of the T[] field erases to Api.
public class ItemsFieldVarCall {
    void use(Object value) {
        var both = (Api & InfraSubApi) value;
        var box = new ItemsBox<>(both);
        box.items[0].call();
    }
}
