package com.example.app;

import com.example.internal.SecretException;

public class Catches {
    void run() {
        try {
            helper();
        } catch (SecretException e) {
            helper();
        }
    }

    private void helper() {
    }
}
