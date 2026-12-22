package com.example.app;

import java.util.List;
import java.util.function.Supplier;

class OrderRepository {
    static void load() {
    }
}

@Legacy
class OldApi {
}

class PortImpl implements Port {
    @Override
    public void send() {
    }
}

class PlainUser {
    private final List<String> names = List.of();
    private int count;

    String first() {
        count++;
        return names.isEmpty() ? null : names.get(0);
    }
}

class RepositoryUser {
    OrderRepository repository;
}

class CallsRepositoryUser {
    void run() {
        OrderRepository.load();
    }
}

class RepositoryArrayUser {
    OrderRepository[] repositories;
}

class LegacyUser {
    OldApi api;
}

class PortUser {
    PortImpl port;
}

// An array type is neither annotated nor assignable to the port, but its element class is.
class PortArrayUser {
    PortImpl[] ports;
}

interface PortClient {
    Port port();
}

interface PortImplClient {
    PortImpl port();
}

interface SupplierClient {
    Supplier<Port> ports();
}

interface StringClient {
    String name();
}

// An array type is no interface, whatever its element class is, and has the visibility of its element class.
interface PortArrayClient {
    Port[] ports();
}

interface PrimitiveClient {
    int size(long value);
}
