package com.example.priority.factory;

// A private constructor and an instance method: breaks factory_methods_are_static only.
public class OrderFactory {
    private OrderFactory() {
    }

    public static OrderFactory create() {
        return new OrderFactory();
    }

    public OrderFactory copy() {
        return this;
    }
}
