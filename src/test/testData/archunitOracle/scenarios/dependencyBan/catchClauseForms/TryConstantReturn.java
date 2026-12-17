package com.example.domain;

import com.example.infrastructure.InfraException;

// javac loads the constant inside the protected range and leaves only the return instruction out of it.
public class TryConstantReturn {
    int use() {
        try {
            return 1;
        } catch (InfraException e) {
            return 0;
        }
    }
}
