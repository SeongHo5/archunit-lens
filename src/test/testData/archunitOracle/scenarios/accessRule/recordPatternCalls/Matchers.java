package com.example.app;

import com.example.infra.InfraPoint;

class DeconstructsPoint {
    int sum(Object value) {
        if (value instanceof InfraPoint(int x, int y)) {
            return x + y;
        }
        return 0;
    }
}

class ChecksPointType {
    boolean check(Object value) {
        return value instanceof InfraPoint point && point != null;
    }
}
