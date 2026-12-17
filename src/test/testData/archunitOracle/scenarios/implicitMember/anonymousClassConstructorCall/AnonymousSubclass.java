package com.example.access;

public class AnonymousSubclass {
    Object worker() {
        return new Thread() {
        };
    }
}
