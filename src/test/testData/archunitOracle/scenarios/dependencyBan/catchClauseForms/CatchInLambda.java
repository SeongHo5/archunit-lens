package com.example.domain;

import com.example.infrastructure.InfraException;
import com.example.shared.Holder;

public class CatchInLambda {
    Runnable task() {
        return () -> {
            try {
                Holder.risky();
            } catch (InfraException e) {
                Holder.recover();
            }
        };
    }
}
