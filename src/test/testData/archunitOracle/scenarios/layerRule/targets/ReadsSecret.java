package com.example.app;

import com.example.internal.Secret;

public interface ReadsSecret {
    static int run() {
        return Secret.count;
    }
}
