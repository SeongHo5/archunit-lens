package com.example.app;

import com.example.internal.Secret;

public interface RemovedSecret {
    static void run() {
        if (false) {
            Secret.reset();
        }
    }
}
