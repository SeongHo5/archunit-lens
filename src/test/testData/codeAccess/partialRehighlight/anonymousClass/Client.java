package com.example.app;

import com.example.gateway.Gateway;

public class Client {
    private final Gateway gateway = new Gateway();

    void first() {
        gateway.open();
    }

    void second() {
        gateway.close();
        Runnable task = new Runnable() {
            public void run() { gateway.open(); }
            void stop() { gateway.close(); }
        };
    }
}
