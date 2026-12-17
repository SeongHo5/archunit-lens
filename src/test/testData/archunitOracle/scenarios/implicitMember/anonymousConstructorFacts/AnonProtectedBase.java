package com.example.anon;

import com.example.support.ProtectedBase;

public class AnonProtectedBase {
    private AnonProtectedBase() {
    }

    static Object make() {
        return new ProtectedBase() {
        };
    }
}
