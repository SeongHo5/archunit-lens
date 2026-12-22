package com.example.app;

import com.example.gateway.Gateway;

public class Client {
    private final Gateway gateway = new Gateway();

    void first() {
        gateway.close();
    }

    void second() {
        gateway.open();
    }

    void third() {
        this.gateway.open();
    }
}
