package com.example.domain;

import com.example.shared.Sources;

public class EnhancedForIterable {
    int count() {
        int count = 0;
        for (String item : Sources.items()) {
            count += item.length();
        }
        return count;
    }
}
