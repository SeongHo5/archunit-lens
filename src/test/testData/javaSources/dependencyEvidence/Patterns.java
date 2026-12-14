package com.example.domain;

import com.example.infrastructure.InfraSupport.Point;

class Patterns {
    int test(Object value) {
        if (value instanceof Point(var x, var y)) {
            return x + y;
        }
        return 0;
    }

    int deconstruct(Object value) {
        return switch (value) {
            case Point(int x, int y) -> x;
            default -> -1;
        };
    }

    int typeSwitch(Object value) {
        return switch (value) {
            case Point point -> 1;
            default -> 0;
        };
    }

    int kindSwitch() {
        return switch (com.example.shared.Holder.kind()) {
            case null -> 0;
            case FIRST -> 1;
            default -> 2;
        };
    }
}
