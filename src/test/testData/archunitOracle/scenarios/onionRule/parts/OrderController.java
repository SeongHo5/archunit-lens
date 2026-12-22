package com.example.shop.adapter.rest;

import com.example.shop.application.PlaceOrder;
import com.example.shop.domain.model.Order;
import com.example.shop.domain.service.Pricing;

public class OrderController {
    void post(Order order) {
        new Pricing().priceOf(order);
        new PlaceOrder().place(order);
    }
}
