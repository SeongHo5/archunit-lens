package com.example.single;

public class Order {
    private final Runnable task = new Runnable() {
        @Override
        public void run() {
        }
    };

    private OrderRepository repository;

    static class Line {
        private OrderRepository repository;
    }

    void run() {
        class Line {
            private OrderRepository repository;
        }
    }
}
