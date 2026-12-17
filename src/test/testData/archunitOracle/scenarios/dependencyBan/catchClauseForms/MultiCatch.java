package com.example.domain;

import com.example.infrastructure.InfraException;
import com.example.infrastructure.InfraFailure;
import com.example.shared.Holder;

public class MultiCatch {
    void use() {
        try {
            Holder.risky();
        } catch (InfraException | InfraFailure e) {
            Holder.recover();
        }
    }
}
