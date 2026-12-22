package com.example.app;

import com.example.internal.Secret;

public interface CallsSecret {
    static void run() {
        Secret.reset();
    }
}
