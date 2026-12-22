package com.example.clients;

import com.example.infrastructure.InfraGateway;
import java.util.List;
import java.util.function.Supplier;

public class GatewayClient {
    // ArchUnit reads the type argument of a field from 0.19.0 on, and an instanceof check from 0.15.0 on.
    private List<InfraGateway> gateways;

    // ArchUnit 1.0.0 does not read a class literal in the body of a lambda.
    private Supplier<Object> type = () -> InfraGateway.class;

    boolean isGateway(Object candidate) {
        return candidate instanceof InfraGateway;
    }

    void run() {
        InfraGateway.report();
    }
}
