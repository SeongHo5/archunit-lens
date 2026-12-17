package com.example.domain;

import com.example.infrastructure.InfraException;
import com.example.shared.Holder;

// javac compiles no catch handler for a try block without code.
public class EmptyTryBody {
    void use() {
        try {
        } catch (InfraException e) {
            Holder.recover();
        }
    }
}
