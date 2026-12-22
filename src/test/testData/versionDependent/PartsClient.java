package com.example.clients;

public class PartsClient {
    Object copyOfPackagePrivate(Part[] parts) {
        return parts.clone();
    }

    Object copyOfPublic(Object[] values) {
        return values.clone();
    }
}

class Part {
}
