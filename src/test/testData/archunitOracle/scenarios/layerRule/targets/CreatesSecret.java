package com.example.app;

import com.example.internal.Secret;

public interface CreatesSecret {
    static void run() {
        new Secret();
    }
}
