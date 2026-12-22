package com.example.app;

import com.example.internal.SecretException;

public interface ThrowsSecret {
    void run() throws SecretException;
}
