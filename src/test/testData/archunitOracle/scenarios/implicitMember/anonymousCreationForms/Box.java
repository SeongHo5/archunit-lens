package com.example.forms;

public class Box<T> {
    private Box(int size) {
    }

    Box() {
    }

    static Box<String> make() {
        return new Box<>() {
        };
    }
}
