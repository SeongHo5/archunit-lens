package com.example.domain.order;

import com.example.domain.shared.Money;
import com.example.infrastructure.persistence.OrderJpaRepository;

class OrderService {
    private Money total;
    private OrderJpaRepository repository;
}
