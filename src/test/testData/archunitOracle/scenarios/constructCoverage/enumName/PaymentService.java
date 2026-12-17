package com.example.service;

public enum PaymentService {
    CARD {
        @Override
        void pay() {
        }
    },
    CASH;

    void pay() {
    }
}
