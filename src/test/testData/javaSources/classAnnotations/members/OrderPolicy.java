package com.example.domain.order;

import org.springframework.stereotype.Service;

class OrderPolicy {
    @Service
    private String cachedPolicy;

    @Service
    void apply() {
    }
}
