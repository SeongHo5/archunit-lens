package com.example.domain;

import com.example.shared.Sources;

public class EnhancedForInterface {
    int count() {
        int count = 0;
        for (String item : Sources.names()) {
            count += item.length();
        }
        return count;
    }
}
