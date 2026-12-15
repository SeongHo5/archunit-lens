package com.example.domain;

import com.example.infrastructure.InfraException;
import com.example.infrastructure.InfraGateway;
import com.example.shared.Holder;

public class CatchingService {
    void use() {
        try {
            Holder.risky();
        } catch (InfraException e) {
            InfraGateway.report();
        }
    }
}
