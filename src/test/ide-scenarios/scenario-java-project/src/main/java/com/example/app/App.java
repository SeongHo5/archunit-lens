package com.example.app;

import com.example.service.Billing;

class App {
    private final Billing billing = new Billing();

    int run() {
        return billing.total();
    }
}
