package com.example.kinds;

public class Holder {
    Port anonymous() {
        return new Port() {
        };
    }

    void local() {
        class LocalPort implements Port {
        }
    }
}
