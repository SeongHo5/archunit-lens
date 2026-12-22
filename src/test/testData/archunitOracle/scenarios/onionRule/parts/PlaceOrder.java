package com.example.shop.application;

import com.example.shop.domain.model.Order;
import com.example.shop.domain.service.Pricing;

public class PlaceOrder {
    public void place(Order order) {
        new Pricing().priceOf(order);
    }
}
