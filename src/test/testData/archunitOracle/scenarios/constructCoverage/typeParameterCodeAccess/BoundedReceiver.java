package com.example.access;

public class BoundedReceiver<T extends Base> {
    void run(T value) {
        value.instanceMethod();
    }
}
