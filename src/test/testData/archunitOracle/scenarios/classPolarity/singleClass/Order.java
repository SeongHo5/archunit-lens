package com.example.single;

public class Order {
    private final OrderRepository repository = new OrderRepository();
    private final Runnable task = new Runnable() {
        @Override
        public void run() {
            repository.save();
        }
    };

    void store() {
        repository.save();
        class Local {
            void run() {
                repository.save();
            }
        }
    }

    public static class Line {
    }
}
