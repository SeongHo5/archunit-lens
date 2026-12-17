package com.example.domain;

import com.example.infrastructure.InfraSubApi;
import com.example.shared.Api;
import com.example.shared.ItemsBox;

// The diamond infers T as the written Api & InfraSubApi, so an element of the T[] field erases to Api, which declares call().
public class ItemsFieldCall {
    void use(Object value) {
        var box = new ItemsBox<>((Api & InfraSubApi) value);
        box.items[0].call();
    }
}
