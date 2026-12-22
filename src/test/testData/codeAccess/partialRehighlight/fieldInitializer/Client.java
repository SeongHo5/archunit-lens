package com.example.app;

import com.example.gateway.Gateway;

public class Client {
    private static final Gateway GATEWAY = new Gateway();

    void first() {
        GATEWAY.close();
    }

    private final int opened = GATEWAY.open();
}
