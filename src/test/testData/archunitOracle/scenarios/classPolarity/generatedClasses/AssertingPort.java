package com.example.generatedclass;

public interface AssertingPort {
    default void check(int value) {
        assert value > 0;
    }
}
