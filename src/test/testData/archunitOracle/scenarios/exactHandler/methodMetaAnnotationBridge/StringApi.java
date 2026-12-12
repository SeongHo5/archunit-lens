package com.example.api;

import com.example.annotations.Internal;

public interface StringApi extends GenericApi<String> {
    @Internal
    @Override
    default void accept(String value) {
    }
}
