package com.example.app;

import com.example.internal.Secret;

public interface NamesSecret {
    static boolean run(Object value) {
        return value instanceof Secret;
    }
}
