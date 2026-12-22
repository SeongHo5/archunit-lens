package com.example.app;
class OrderService {
    int count;
    OrderService() { this(1); }
    OrderService(int count) { }
    int read() { return count; }
    void run() { helper(); }
    private void helper() { }
    static OrderService create() { return new OrderService(); }
    Runnable reference() { return this::helper; }
}
