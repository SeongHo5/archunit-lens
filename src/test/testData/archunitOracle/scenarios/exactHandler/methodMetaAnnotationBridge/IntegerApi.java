package com.example.api;

public interface IntegerApi extends GenericApi<Integer> {
    @Override
    default void accept(Integer value) {
    }
}
