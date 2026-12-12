package com.example.model;

public class Holder {
    private Holder() {
    }

    Object task() {
        return new Object() {
            private void helper() {
            }
        };
    }
}
