package com.example.domain;

import com.example.infrastructure.InfraException;
import com.example.shared.Holder;

public class CatchClause {
    void use() {
        try {
            Holder.risky();
        } catch (InfraException e) {
            throw new IllegalStateException(e);
        }
    }
}
