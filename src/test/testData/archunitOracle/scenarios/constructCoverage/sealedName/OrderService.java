package com.example.service;

public sealed interface OrderService permits StandardOrderService, ExpressOrder, LegacyOrder {
}
