package com.example.domain;

import java.math.BigDecimal;

public record Line(String sku, int quantity, BigDecimal price) {
    public Line {
        if (quantity < 0) {
            throw new IllegalArgumentException();
        }
    }

    BigDecimal total() {
        return price.multiply(BigDecimal.valueOf(quantity));
    }
}
