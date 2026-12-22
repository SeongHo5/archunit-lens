package com.example.construct;

class Overloads<T> {
    public T value;

    private <S extends T> Overloads(S value) {
        this.value = value;
    }

    Overloads() {
    }

    final T get() {
        return value;
    }

    static void get(int index) {
    }
}
