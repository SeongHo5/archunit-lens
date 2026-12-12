package com.example.domain;

import com.example.shared.Sources;

public class EnhancedForArray {
    int count() {
        int count = 0;
        for (Object infra : Sources.infras()) {
            count += infra.hashCode();
        }
        return count;
    }
}
