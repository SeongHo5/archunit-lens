package com.example.app;

import com.example.internal.Secret;

public interface LiteralSecret {
    static Object run() {
        return Secret.class;
    }
}
