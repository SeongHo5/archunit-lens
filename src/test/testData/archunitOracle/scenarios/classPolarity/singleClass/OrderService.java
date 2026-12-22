package com.example.single;

public class OrderService {
    private final OrderRepository repository = new OrderRepository();

    void store() {
        repository.save();
    }
}
