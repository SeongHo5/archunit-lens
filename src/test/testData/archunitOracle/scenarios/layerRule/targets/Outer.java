package com.example.app;

import com.example.internal.Secret;

public interface Outer {
    interface Nested {
        Secret secret();
    }
}
